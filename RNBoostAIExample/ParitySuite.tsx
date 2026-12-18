/**
 * Boost.ai React Native — automated on-device Parity Suite
 *
 * A scripted, tap-to-run sequence against the public demo bot that exercises the headless
 * `BoostAI` API and prints PASS / FAIL / INFO per check together with the actual value. The step
 * ids and output format are identical on iOS and Android so two screenshots (or two logcat/Metro
 * dumps of the `[PARITY]` JSON line) can be compared side by side. See docs/TESTING.md.
 *
 * Rules the steps follow:
 * - Every step is independent: it sets up its own preconditions (fresh conversation, language)
 *   and a failure never aborts the run.
 * - Every step runs under a timeout, so a native promise that never settles reports FAIL.
 * - INFO rows have no single right answer on one device; their value must MATCH across platforms.
 * - The suite leaves the custom config and backend setters at SDK defaults when it finishes,
 *   except `setVanId` (no way to unset) — restart the app before using the Test Bench again.
 */

import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
    AppState,
    Platform,
    ScrollView,
    StyleSheet,
    Text,
    TouchableOpacity,
    View,
} from 'react-native';
import { BoostAI, BoostAIChatView } from '@boostai/mobile-sdk-react-native';
import type {
    APIMessage,
    BoostAIChatViewRef,
    ChatConfig,
    FeedbackValue,
    Link,
    Response,
} from '@boostai/mobile-sdk-react-native';

const DOMAIN = 'sdk.boost.ai';
const LANGUAGE = 'en-US';
/** Upper bound on conversations started by step 36 while looking for a served language. */
const MAX_LANGUAGE_PROBES = 4;
const STEP_TIMEOUT_MS = 20000;
const TESTER_TIMEOUT_MS = 180000;
/** Void setters hop to the native main queue; give them a moment before the next call reads state. */
const SETTLE_MS = 200;
/** SDK defaults (identical in iOS 1.3.5 and Android 1.3.2 ChatBackend) used to restore state. */
const SDK_DEFAULT_MAX_INPUT_CHARS = 110;
const SDK_DEFAULT_POLL_INTERVAL_MS = 2500;
const SDK_DEFAULT_PRIVACY_POLICY_URL = 'https://www.boost.ai/privacy-policy';
const SCENARIO_TITLE = 'Parity Suite';
const CHAT_STATUSES = ['virtual_agent', 'in_human_chat_queue', 'assigned_to_human', 'unknown'];
const CAMEL_CASE = /^[a-z][A-Za-z0-9]*$/;

type Status = 'PEND' | 'RUN' | 'WAIT' | 'PASS' | 'FAIL' | 'INFO' | 'SKIP';

interface Outcome {
    status: Status;
    detail: string;
    /** Long-form value (fingerprint path lists); shown when the row is tapped. */
    full?: string;
}

interface Result extends Outcome {
    id: string;
    title: string;
    ms: number;
}

interface EventCounts {
    message: number;
    config: number;
    backend: number;
    ui: number;
    error: number;
    uiNames: string[];
}

interface Ctx {
    events: EventCounts;
    serverConfig?: ChatConfig;
    /** Language served by the bot other than LANGUAGE, picked from the server config. */
    /** Other configured languages, most complete message set first (stub languages last). */
    languageCandidates?: string[];
    /** A non-default language the bot was observed to actually answer in (set by step 36). */
    otherLanguage?: string;
    /** Bot text of the default-language welcome, to tell a real translation from a relabelled one. */
    defaultWelcomeText?: string;
    /** Filter option chosen for the customer scenario (expected in the chat header). */
    scenarioFilter?: { title: string; values: string[] };
    waitForTester: (prompt: string) => Promise<boolean>;
    mountChatView: () => Promise<BoostAIChatViewRef>;
    unmountChatView: () => void;
    isMounted: () => boolean;
}

interface Step {
    id: string;
    title: string;
    timeoutMs?: number;
    run: (ctx: Ctx) => Promise<Outcome>;
}

// ==================== helpers ====================

const pass = (detail: string, full?: string): Outcome => ({ status: 'PASS', detail, full });
const fail = (detail: string, full?: string): Outcome => ({ status: 'FAIL', detail, full });
const info = (detail: string, full?: string): Outcome => ({ status: 'INFO', detail, full });
const skip = (detail: string): Outcome => ({ status: 'SKIP', detail });
const check = (ok: boolean, detail: string, full?: string): Outcome =>
    ok ? pass(detail, full) : fail(detail, full);

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

function withTimeout<T>(promise: Promise<T>, ms: number): Promise<T> {
    return new Promise<T>((resolve, reject) => {
        const timer = setTimeout(
            () => reject(new Error(`TIMEOUT: no result after ${ms / 1000}s`)),
            ms,
        );
        promise.then(
            (value) => {
                clearTimeout(timer);
                resolve(value);
            },
            (error) => {
                clearTimeout(timer);
                reject(error);
            },
        );
    });
}

function describeError(e: unknown): string {
    const err = e as { code?: unknown; message?: unknown } | null;
    const code = err && typeof err.code === 'string' && err.code ? err.code : 'NO_CODE';
    const message = err && typeof err.message === 'string' ? err.message : String(e);
    return `${code}: ${message}`;
}

/** Settles a promise into either its value or the error, never throwing. */
async function settle<T>(p: Promise<T>): Promise<{ ok: true; value: T } | { ok: false; error: any }> {
    try {
        return { ok: true, value: await p };
    } catch (error) {
        return { ok: false, error };
    }
}

function short(value: unknown, max = 140): string {
    let text: string;
    if (value === undefined) {
        text = 'undefined';
    } else if (typeof value === 'string') {
        text = JSON.stringify(value);
    } else {
        try {
            // Sorted keys, so the same value prints identically on iOS and Android
            text = canonical(value);
        } catch {
            text = String(value);
        }
    }
    return text.length > max ? `${text.slice(0, max)}…` : text;
}

const isObject = (v: unknown): v is Record<string, any> =>
    typeof v === 'object' && v !== null && !Array.isArray(v);

/** JSON with sorted keys, so equal objects serialize identically on both platforms. */
function canonical(value: unknown): string {
    if (Array.isArray(value)) {
        return `[${value.map(canonical).join(',')}]`;
    }
    if (isObject(value)) {
        return `{${Object.keys(value)
            .sort()
            .map((k) => `${JSON.stringify(k)}:${canonical(value[k])}`)
            .join(',')}}`;
    }
    return JSON.stringify(value) ?? 'undefined';
}

/** 32-bit FNV-1a, hex. Only used to compare fingerprints across screenshots. */
/* eslint-disable no-bitwise */
function hash(text: string): string {
    let h = 0x811c9dc5;
    for (let i = 0; i < text.length; i++) {
        h ^= text.charCodeAt(i);
        h = Math.imul(h, 0x01000193);
    }
    return (h >>> 0).toString(16).padStart(8, '0');
}
/* eslint-enable no-bitwise */

/**
 * Leaf paths of a JSON value. `withValues` → `a.b[0]=1`; otherwise array indices collapse to
 * `[]` and only the type is kept (`a.b[]:number`), giving a value-independent shape.
 * Null leaves are kept on purpose: "key present with null" vs "key absent" is a parity bug.
 */
function leafPaths(value: unknown, withValues: boolean, prefix = ''): string[] {
    if (Array.isArray(value)) {
        if (value.length === 0) {
            return [`${prefix}=[]`];
        }
        const paths = value.flatMap((v, i) =>
            leafPaths(v, withValues, `${prefix}[${withValues ? i : ''}]`),
        );
        return withValues ? paths : Array.from(new Set(paths));
    }
    if (isObject(value)) {
        const keys = Object.keys(value);
        if (keys.length === 0) {
            return [`${prefix}={}`];
        }
        return keys.flatMap((k) => leafPaths(value[k], withValues, prefix ? `${prefix}.${k}` : k));
    }
    if (withValues) {
        return [`${prefix}=${JSON.stringify(value)}`];
    }
    return [`${prefix}:${value === null ? 'null' : typeof value}`];
}

function fingerprint(value: unknown, withValues: boolean): { hash: string; count: number; list: string } {
    const paths = leafPaths(value, withValues).sort();
    const list = paths.join('\n');
    return { hash: hash(list), count: paths.length, list };
}

/**
 * Keys that are not camelCase. Skips the language-code level under `messages` and free-form
 * subtrees (`customPayload`, `json`).
 */
function nonCamelKeys(value: unknown, path = ''): string[] {
    if (Array.isArray(value)) {
        return value.flatMap((v, i) => nonCamelKeys(v, `${path}[${i}]`));
    }
    if (!isObject(value)) {
        return [];
    }
    return Object.keys(value).flatMap((k) => {
        const child = path ? `${path}.${k}` : k;
        if (k === 'customPayload' || k === 'json') {
            return [];
        }
        if (path === 'messages') {
            return nonCamelKeys(value[k], child);
        }
        const own = CAMEL_CASE.test(k) ? [] : [child];
        return [...own, ...nonCamelKeys(value[k], child)];
    });
}

function responsesOf(msg: APIMessage | null | undefined): Response[] {
    if (!msg) {
        return [];
    }
    return [...(msg.responses ?? []), ...(msg.response ? [msg.response] : [])];
}

function elementCount(msg: APIMessage | null | undefined): number {
    return responsesOf(msg).reduce((n, r) => n + (r.elements?.length ?? 0), 0);
}

function linksOf(msg: APIMessage | null | undefined): Link[] {
    return responsesOf(msg).flatMap((r) =>
        (r.elements ?? []).flatMap((e) => e.payload?.links ?? []),
    );
}

/** Concatenated text/html of all bot elements in a message (welcome text comparison). */
function botText(msg: APIMessage | null | undefined): string {
    return responsesOf(msg)
        .filter((r) => r.source === 'bot')
        .flatMap((r) => r.elements ?? [])
        .map((e) => e.payload?.text ?? e.payload?.html ?? '')
        .join('\n')
        .trim();
}

function lastBotResponse(msg: APIMessage | null | undefined): Response | undefined {
    return responsesOf(msg)
        .filter((r) => r.source === 'bot')
        .pop();
}

/** Resets local conversation state and pins the language, then starts a new conversation. */
async function freshConversation(options?: Parameters<typeof BoostAI.start>[0]): Promise<APIMessage> {
    BoostAI.resetConversation();
    BoostAI.setLanguageCode(LANGUAGE);
    await sleep(SETTLE_MS);
    return BoostAI.start(options);
}

/** Restores everything the suite may have changed (except vanId). */
async function restoreDefaults(): Promise<void> {
    await settle(BoostAI.setCustomConfig({}));
    BoostAI.setFilterValues(null);
    BoostAI.setCustomPayload(null);
    BoostAI.setReference('');
    BoostAI.setSkill(null);
    BoostAI.setPollInterval(SDK_DEFAULT_POLL_INTERVAL_MS);
    BoostAI.setClean(false);
    BoostAI.setAllowDeleteConversation(false);
    BoostAI.setAllowAutomaticResetConversationState(true);
    BoostAI.setMaxInputChars(SDK_DEFAULT_MAX_INPUT_CHARS);
    BoostAI.setPrivacyPolicyUrl(SDK_DEFAULT_PRIVACY_POLICY_URL);
    BoostAI.setAcceptLanguageHeader(null);
    BoostAI.setLanguageCode(LANGUAGE);
    await sleep(SETTLE_MS);
}

// ==================== steps ====================

const feedbackStep = (id: string, value: FeedbackValue, code: number): Step => ({
    id,
    title: `sendFeedback '${value}' (→${code})`,
    run: async () => {
        const start = await freshConversation();
        const target = lastBotResponse(start);
        if (!target?.id) {
            return fail(`no bot response id in start(): ${short(start)}`);
        }
        if (value.startsWith('remove_')) {
            // Removing feedback only makes sense after giving it.
            await BoostAI.sendFeedback(target.id, value === 'remove_positive' ? 'positive' : 'negative');
        }
        const res = await BoostAI.sendFeedback(target.id, value);
        return pass(`resolved ${short(res, 80)}`);
    },
});

const STEPS: Step[] = [
    {
        id: '01',
        title: 'initialize(domain) resolves config',
        run: async (ctx) => {
            const cfg = await BoostAI.initialize(DOMAIN);
            BoostAI.setLanguageCode(LANGUAGE);
            ctx.serverConfig = cfg;
            const ok = isObject(cfg) && (isObject(cfg.messages) || isObject(cfg.chatPanel));
            return check(ok, `keys=${isObject(cfg) ? Object.keys(cfg).sort().join(',') : short(cfg)}`);
        },
    },
    {
        id: '02',
        title: 'getConfig shape (camelCase, no dotted keys)',
        run: async (ctx) => {
            const cfg = await BoostAI.getConfig();
            ctx.serverConfig = cfg;
            const languages = Object.keys(cfg?.messages ?? {}).sort();
            // Both SDKs fill every language with the default (English) messages, so rank by how many
            // messages are actually translated: stub languages sink to the end.
            const base = cfg.messages?.[LANGUAGE] ?? {};
            const translated = (lang: string) =>
                Object.entries(cfg.messages?.[lang] ?? {}).filter(
                    ([key, value]) => canonical(value) !== canonical((base as Record<string, unknown>)[key]),
                ).length;
            ctx.languageCandidates = languages
                .filter((l) => l !== LANGUAGE)
                .map((l) => ({ l, n: translated(l) }))
                .sort((a, b) => b.n - a.n || a.l.localeCompare(b.l))
                .map(({ l }) => l);
            const bad = nonCamelKeys(cfg);
            const ok = languages.length > 0 && isObject(cfg.chatPanel) && bad.length === 0;
            return check(
                ok,
                `langs=${languages.join(',')} chatPanel=${isObject(cfg.chatPanel)} badKeys=${bad.length}${
                    bad.length ? ` e.g. ${bad.slice(0, 3).join(' ')}` : ''
                }`,
                bad.join('\n'),
            );
        },
    },
    {
        id: '03',
        title: 'getConfig fingerprint (must match across platforms)',
        run: async () => {
            const fp = fingerprint(await BoostAI.getConfig(), true);
            return info(`hash=${fp.hash} leaves=${fp.count}`, fp.list);
        },
    },
    {
        id: '04',
        title: 'getConfig → setCustomConfig round-trip',
        run: async () => {
            const before = await BoostAI.getConfig();
            const applied = await settle(BoostAI.setCustomConfig(before));
            const after = await BoostAI.getConfig();
            await settle(BoostAI.setCustomConfig({}));
            if (!applied.ok) {
                return fail(`setCustomConfig(getConfig()) rejected: ${describeError(applied.error)}`);
            }
            const same = canonical(before) === canonical(after);
            return check(
                same,
                `accepted=true stable=${same} hash ${hash(canonical(before))}→${hash(canonical(after))}`,
            );
        },
    },
    {
        id: '05',
        title: 'start() welcome message',
        run: async () => {
            const res = await freshConversation();
            const id = res.conversation?.id;
            const status = res.conversation?.state?.chatStatus;
            const bot = lastBotResponse(res);
            const ok =
                typeof id === 'string' &&
                id.length > 0 &&
                elementCount(res) > 0 &&
                CHAT_STATUSES.includes(String(status)) &&
                typeof bot?.language === 'string';
            return check(
                ok,
                `convId=${id ? 'yes' : short(id)} elements=${elementCount(res)} status=${status} lang=${bot?.language}`,
            );
        },
    },
    {
        id: '06',
        title: 'start() response shape (must match across platforms)',
        run: async () => {
            const res = await freshConversation();
            const fp = fingerprint(res, false);
            const bad = nonCamelKeys(res);
            const detail = `shape=${fp.hash} paths=${fp.count} badKeys=${bad.length}`;
            return bad.length ? fail(`${detail} e.g. ${bad.slice(0, 3).join(' ')}`, fp.list) : info(detail, fp.list);
        },
    },
    {
        id: '07',
        title: 'start({skipWelcomeMessage:true}) → 0 elements',
        run: async () => {
            const res = await freshConversation({ skipWelcomeMessage: true });
            return check(elementCount(res) === 0, `elements=${elementCount(res)} convId=${res.conversation?.id ? 'yes' : 'no'}`);
        },
    },
    {
        id: '08',
        title: 'getConversationId === start().conversation.id',
        run: async () => {
            const res = await freshConversation();
            const id = await BoostAI.getConversationId();
            return check(!!id && id === res.conversation?.id, `match=${id === res.conversation?.id} type=${typeof id}`);
        },
    },
    {
        id: '09',
        title: "sendMessage('hello')",
        run: async () => {
            await freshConversation();
            const res = await BoostAI.sendMessage('hello');
            return check(elementCount(res) > 0, `elements=${elementCount(res)} lang=${lastBotResponse(res)?.language}`);
        },
    },
    {
        id: '10',
        title: 'actionButton(first action_link)',
        run: async () => {
            const link = linksOf(await freshConversation()).find((l) => l.type === 'action_link');
            if (!link) {
                return fail('no action_link in welcome message');
            }
            const res = await BoostAI.actionButton(link.id);
            return check(elementCount(res) > 0, `id=${link.id} elements=${elementCount(res)}`);
        },
    },
    {
        id: '11',
        title: 'urlButton(first link) resolves',
        run: async () => {
            const links = linksOf(await freshConversation());
            const link = links.find((l) => l.type === 'external_link') ?? links[0];
            if (!link) {
                return fail('no link in welcome message');
            }
            const res = await BoostAI.urlButton(link.id);
            return check(res === null || res === undefined, `id=${link.id} type=${link.type} → ${short(res)}`);
        },
    },
    {
        id: '12',
        title: 'triggerAction(first action_link id)',
        run: async () => {
            const link = linksOf(await freshConversation()).find((l) => l.type === 'action_link');
            if (!link) {
                return fail('no action_link in welcome message');
            }
            const res = await BoostAI.triggerAction(link.id);
            return pass(`id=${link.id} elements=${elementCount(res)}`);
        },
    },
    {
        id: '13',
        title: "clientTyping('Hello') → {length,maxLength}",
        run: async () => {
            await freshConversation();
            const res = await BoostAI.clientTyping('Hello');
            const keys = isObject(res) ? Object.keys(res).sort().join(',') : typeof res;
            const ok =
                isObject(res) &&
                keys === 'length,maxLength' &&
                res.length === 5 &&
                typeof res.maxLength === 'number' &&
                res.maxLength > 0;
            return check(ok, `${short(res)} keys=${keys}`);
        },
    },
    {
        id: '14',
        title: "clientTyping('👍🏽ab') length (JS length 6)",
        run: async () => {
            await freshConversation();
            const res = await BoostAI.clientTyping('👍🏽ab');
            // iOS counts grapheme clusters (3), Android UTF-16 units (6): SDK-inherent, compare only.
            return info(`length=${res.length} maxLength=${res.maxLength}`);
        },
    },
    {
        id: '15',
        title: 'setMaxInputChars(200) → clientTyping.maxLength',
        run: async () => {
            await freshConversation();
            BoostAI.setMaxInputChars(200);
            await sleep(SETTLE_MS);
            const res = await BoostAI.clientTyping('x');
            BoostAI.setMaxInputChars(SDK_DEFAULT_MAX_INPUT_CHARS);
            return check(res.maxLength === 200, `maxLength=${res.maxLength}`);
        },
    },
    feedbackStep('16', 'positive', 1),
    feedbackStep('17', 'remove_positive', 0),
    feedbackStep('18', 'negative', -1),
    feedbackStep('19', 'remove_negative', -2),
    {
        id: '20',
        title: 'sendFeedback(id, 5) native rejects with code',
        run: async () => {
            const target = lastBotResponse(await freshConversation());
            if (!target?.id) {
                return fail('no bot response id');
            }
            const r = await settle(BoostAI.sendFeedback(target.id, 5));
            if (r.ok) {
                return fail(`resolved (invalid value accepted): ${short(r.value, 60)}`);
            }
            return check(typeof r.error?.code === 'string', describeError(r.error));
        },
    },
    {
        id: '21',
        title: "sendFeedback(id, 'bogus') rejects in JS",
        run: async () => {
            const r = await settle(BoostAI.sendFeedback('0', 'bogus' as FeedbackValue));
            return check(!r.ok, r.ok ? 'resolved' : describeError(r.error));
        },
    },
    {
        id: '22',
        title: "sendConversationFeedback(1,'parity')",
        run: async () => {
            await freshConversation();
            const res = await BoostAI.sendConversationFeedback(1, 'parity suite');
            return pass(`resolved ${short(res, 80)}`);
        },
    },
    {
        id: '23',
        title: 'resetConversation clears conversationId',
        run: async () => {
            await freshConversation();
            BoostAI.resetConversation();
            await sleep(SETTLE_MS);
            const id = await BoostAI.getConversationId();
            return check(id === null, `after reset → ${short(id)}`);
        },
    },
    {
        id: '24',
        title: 'setConversationId + resume() carries id',
        run: async () => {
            await freshConversation();
            const saved = await BoostAI.getConversationId();
            if (!saved) {
                return fail('no conversation id after start');
            }
            BoostAI.resetConversation();
            BoostAI.setConversationId(saved);
            await sleep(SETTLE_MS);
            const res = await BoostAI.resume();
            const ok = res.conversation?.id === saved && Array.isArray(res.responses);
            return check(ok, `sameId=${res.conversation?.id === saved} history=${res.responses?.length}`);
        },
    },
    {
        id: '25',
        title: 'resume({conversationId}) carries id',
        run: async () => {
            await freshConversation();
            const saved = await BoostAI.getConversationId();
            if (!saved) {
                return fail('no conversation id after start');
            }
            BoostAI.resetConversation();
            await sleep(SETTLE_MS);
            const res = await BoostAI.resume({ conversationId: saved });
            return check(res.conversation?.id === saved, `sameId=${res.conversation?.id === saved} history=${res.responses?.length}`);
        },
    },
    {
        id: '26',
        title: 'resume() returns history',
        run: async () => {
            await freshConversation();
            await BoostAI.sendMessage('hello');
            const res = await BoostAI.resume();
            const n = res.responses?.length ?? 0;
            return check(n >= 2, `responses=${n} status=${res.conversation?.state?.chatStatus}`);
        },
    },
    {
        id: '27',
        title: 'stop() resolves',
        run: async () => {
            await freshConversation();
            const res = await BoostAI.stop();
            return pass(`status=${res?.conversation?.state?.chatStatus} blocked=${res?.conversation?.state?.isBlocked}`);
        },
    },
    {
        id: '28',
        title: 'delete() resolves',
        run: async () => {
            await freshConversation();
            BoostAI.setAllowDeleteConversation(true);
            await sleep(SETTLE_MS);
            const r = await settle(BoostAI.delete());
            BoostAI.setAllowDeleteConversation(false);
            if (!r.ok) {
                return fail(describeError(r.error));
            }
            const idAfter = await BoostAI.getConversationId();
            return pass(`resolved; idAfter=${idAfter === null ? 'null' : 'set'}`);
        },
    },
    {
        id: '29',
        title: 'getMessages() array',
        run: async () => {
            await freshConversation();
            const list = await BoostAI.getMessages();
            const firstKeys = isObject(list?.[0]) ? Object.keys(list[0]).sort().join(',') : short(list?.[0]);
            return check(Array.isArray(list) && list.length > 0, `count=${list?.length} first=${firstKeys}`);
        },
    },
    {
        id: '30',
        title: 'downloadConversation() → {download:string}',
        run: async () => {
            await freshConversation();
            const res = await BoostAI.downloadConversation();
            const ok = typeof res?.download === 'string' && res.download.length > 0;
            return check(ok, `type=${typeof res} keys=${isObject(res) ? Object.keys(res).join(',') : '-'} len=${res?.download?.length}`);
        },
    },
    {
        id: '31',
        title: 'poll() outside human chat settles w/ message',
        run: async () => {
            await freshConversation();
            const r = await settle(BoostAI.poll());
            if (r.ok) {
                return info(`resolved ${short(r.value, 80)}`);
            }
            const hasMessage = typeof r.error?.message === 'string' && r.error.message.length > 0;
            return check(hasMessage && typeof r.error?.code === 'string', describeError(r.error));
        },
    },
    {
        id: '32',
        title: 'pollStop() resolves',
        run: async () => {
            await freshConversation();
            await BoostAI.pollStop();
            return pass('resolved');
        },
    },
    {
        id: '33',
        title: 'error shape: sendSmartReply outside human chat',
        run: async (ctx) => {
            await freshConversation();
            const errorsBefore = ctx.events.error;
            const r = await settle(BoostAI.sendSmartReply('parity'));
            await sleep(SETTLE_MS);
            if (r.ok) {
                return fail(`resolved (expected rejection): ${short(r.value, 60)}`);
            }
            const ok =
                typeof r.error?.code === 'string' &&
                r.error.code.length > 0 &&
                typeof r.error?.message === 'string' &&
                r.error.message.length > 0;
            return check(ok, `${describeError(r.error)} onError+${ctx.events.error - errorsBefore}`);
        },
    },
    {
        id: '34',
        title: 'backend setters do not throw; start still works',
        run: async () => {
            const calls: Array<[string, () => void]> = [
                ['setCustomPayload', () => BoostAI.setCustomPayload({ suite: 'parity', n: 1, f: 1.5, nested: { ok: true } })],
                ['setCustomPayload(null)', () => BoostAI.setCustomPayload(null)],
                ['setReference', () => BoostAI.setReference('parity-suite')],
                ['setSkill(null)', () => BoostAI.setSkill(null)],
                ['setPollInterval', () => BoostAI.setPollInterval(SDK_DEFAULT_POLL_INTERVAL_MS)],
                ['setClean', () => BoostAI.setClean(false)],
                ['setAllowDeleteConversation', () => BoostAI.setAllowDeleteConversation(false)],
                ['setAllowAutomaticResetConversationState', () => BoostAI.setAllowAutomaticResetConversationState(true)],
                ['setMaxInputChars', () => BoostAI.setMaxInputChars(SDK_DEFAULT_MAX_INPUT_CHARS)],
                ['setPrivacyPolicyUrl', () => BoostAI.setPrivacyPolicyUrl(SDK_DEFAULT_PRIVACY_POLICY_URL)],
                ['setAcceptLanguageHeader', () => BoostAI.setAcceptLanguageHeader(LANGUAGE)],
                ['setAcceptLanguageHeader(null)', () => BoostAI.setAcceptLanguageHeader(null)],
                ['setUserToken(null)', () => BoostAI.setUserToken(null)],
                ['setCertificatePinningEnabled(false)', () => BoostAI.setCertificatePinningEnabled(false)],
            ];
            const threw = calls
                .map(([name, fn]) => {
                    try {
                        fn();
                        return null;
                    } catch (e) {
                        return `${name}: ${describeError(e)}`;
                    }
                })
                .filter((x): x is string => x !== null);
            BoostAI.setReference('');
            const res = await freshConversation();
            return check(
                threw.length === 0 && elementCount(res) > 0,
                `${calls.length - threw.length}/${calls.length} ok; start elements=${elementCount(res)}`,
                threw.join('\n'),
            );
        },
    },
    {
        id: '35',
        title: 'setFilterValues([..]) then (null) clears',
        run: async () => {
            // The effect of filter values is not observable headlessly; this proves both calls are
            // accepted (null must not crash or be coerced) and START still works afterwards.
            // Whether config filter values apply again after null is checked visually in step 38.
            BoostAI.setFilterValues(['parity-x']);
            const withFilter = await freshConversation();
            BoostAI.setFilterValues(null);
            const cleared = await freshConversation();
            return check(
                elementCount(cleared) > 0,
                `withFilter elements=${elementCount(withFilter)} cleared elements=${elementCount(cleared)}`,
            );
        },
    },
    {
        id: '36',
        title: 'customer: find a language the bot serves (start({language}))',
        run: async (ctx) => {
            const candidates = (ctx.languageCandidates ?? []).slice(0, MAX_LANGUAGE_PROBES);
            if (candidates.length === 0) {
                return skip('server config has only one language');
            }
            // A language can be configured without content: the bot then answers in its default
            // language, sometimes still labelled with the requested one. A language only counts as
            // served when the label matches AND the welcome text differs from the default one.
            ctx.defaultWelcomeText = botText(await freshConversation({ language: LANGUAGE }));
            const tried: string[] = [];
            for (const candidate of candidates) {
                const res = await freshConversation({ language: candidate });
                const lang = lastBotResponse(res)?.language;
                const translated = botText(res) !== '' && botText(res) !== ctx.defaultWelcomeText;
                tried.push(`${candidate}→${lang}${translated ? '' : '(untranslated)'}`);
                if (lang === candidate && translated) {
                    ctx.otherLanguage = candidate;
                    return pass(`served=${candidate} (tried ${tried.join(' ')})`);
                }
            }
            return info(`no other language served (tried ${tried.join(' ')}); step 37 skipped`);
        },
    },
    {
        id: '37',
        title: 'customer: setCustomConfig(filterValues+startLanguage) → start()',
        run: async (ctx) => {
            if (!ctx.otherLanguage) {
                return skip('step 36 found no other language the bot serves');
            }
            const options = ctx.serverConfig?.chatPanel?.header?.filters?.options ?? [];
            const defaults = canonical(ctx.serverConfig?.chatPanel?.header?.filters?.filterValues ?? null);
            const chosen = [...options]
                .sort((a, b) => a.id - b.id)
                .filter((o) => canonical(o.values) !== defaults)
                .pop();
            ctx.scenarioFilter = chosen ? { title: chosen.title, values: chosen.values } : undefined;
            const scenario: ChatConfig = {
                chatPanel: {
                    header: {
                        title: SCENARIO_TITLE,
                        filters: { filterValues: chosen ? chosen.values : ['parity-suite'] },
                    },
                    settings: { startLanguage: ctx.otherLanguage },
                },
            };
            BoostAI.setFilterValues(null);
            await BoostAI.setCustomConfig(scenario);
            // freshConversation pins setLanguageCode(LANGUAGE): only startLanguage can yield otherLanguage.
            const res = await freshConversation();
            const lang = lastBotResponse(res)?.language;
            const translated = botText(res) !== ctx.defaultWelcomeText;
            return check(
                lang === ctx.otherLanguage && translated,
                `startLanguage=${ctx.otherLanguage} got=${lang} translatedWelcome=${translated} filter=${
                    chosen ? chosen.title : 'n/a'
                }`,
            );
        },
    },
    {
        id: '38',
        title: 'MANUAL: openChatModal shows scenario config',
        timeoutMs: TESTER_TIMEOUT_MS,
        run: async (ctx) => {
            const uiBefore = ctx.events.uiNames.length;
            BoostAI.openChatModal();
            const filterText = ctx.scenarioFilter ? `, header filter "${ctx.scenarioFilter.title}"` : '';
            const ok = await ctx.waitForTester(
                `Chat should show title "${SCENARIO_TITLE}"${filterText}, text in ${ctx.otherLanguage ?? LANGUAGE}. ` +
                    'Close the chat with its own close/minimize button, then tap PASS or FAIL here. ' +
                    'The app (this screen) must still be open after closing.',
            );
            await restoreDefaults();
            const names = ctx.events.uiNames.slice(uiBefore);
            return check(ok, `tester=${ok ? 'PASS' : 'FAIL'} uiEvents=${names.join(',') || 'none'}`);
        },
    },
    {
        id: '39',
        title: 'onUIEvent during chat (chatPanelOpened, camelCase)',
        run: async (ctx) => {
            const names = ctx.events.uiNames;
            const bad = names.filter((n) => !CAMEL_CASE.test(n));
            return check(
                names.includes('chatPanelOpened') && bad.length === 0,
                `count=${names.length} names=${Array.from(new Set(names)).join(',') || 'none'}`,
            );
        },
    },
    {
        id: '40',
        title: 'onMessageReceived fired during run',
        run: async (ctx) => check(ctx.events.message > 0, `count=${ctx.events.message}`),
    },
    {
        id: '41',
        title: 'onConfigReceived fired during run',
        // The event fires when the config is fetched from the network. The example app already
        // initialises at startup, so step 01 usually gets the cached config and no event fires.
        run: async (ctx) =>
            ctx.events.config > 0
                ? pass(`count=${ctx.events.config}`)
                : info('count=0 (config was cached before the run; the event fires on a network fetch)'),
    },
    {
        id: '42',
        title: 'onBackendEvent / onError counts',
        run: async (ctx) => info(`backend=${ctx.events.backend} error=${ctx.events.error}`),
    },
    {
        id: '43',
        title: 'setVanId does not throw (irreversible: restart app after)',
        run: async () => {
            BoostAI.setVanId(0);
            return pass('no throw');
        },
    },
    {
        id: '44',
        title: 'ChatView ref.close() keeps host screen',
        run: async (ctx) => {
            const ref = await ctx.mountChatView();
            await sleep(2500);
            ref.close();
            await sleep(1500);
            const alive = ctx.isMounted() && AppState.currentState === 'active';
            ctx.unmountChatView();
            return check(alive, `suite mounted=${ctx.isMounted()} appState=${AppState.currentState}`);
        },
    },
];

// ==================== component ====================

const emptyCounts = (): EventCounts => ({ message: 0, config: 0, backend: 0, ui: 0, error: 0, uiNames: [] });

const pending = (): Result[] =>
    STEPS.map((s) => ({ id: s.id, title: s.title, status: 'PEND', detail: '', ms: 0 }));

export function ParitySuite(): React.JSX.Element {
    const [results, setResults] = useState<Result[]>(pending);
    const [running, setRunning] = useState(false);
    const [finishedAt, setFinishedAt] = useState<string | null>(null);
    const [expanded, setExpanded] = useState<string | null>(null);
    const [prompt, setPrompt] = useState<string | null>(null);
    const [showChatView, setShowChatView] = useState(false);

    const events = useRef<EventCounts>(emptyCounts());
    const testerAnswer = useRef<((ok: boolean) => void) | null>(null);
    const chatRef = useRef<BoostAIChatViewRef>(null);
    const mounted = useRef(true);

    useEffect(() => {
        mounted.current = true;
        const subs = [
            BoostAI.addMessageListener(() => {
                events.current.message++;
            }),
            BoostAI.addConfigListener(() => {
                events.current.config++;
            }),
            BoostAI.addBackendEventListener(() => {
                events.current.backend++;
            }),
            BoostAI.addErrorListener(() => {
                events.current.error++;
            }),
            BoostAI.addUIEventListener(({ event }) => {
                events.current.ui++;
                events.current.uiNames.push(String(event));
            }),
        ];
        return () => {
            mounted.current = false;
            subs.forEach((s) => s.remove());
        };
    }, []);

    const update = useCallback((id: string, patch: Partial<Result>) => {
        setResults((prev) => prev.map((r) => (r.id === id ? { ...r, ...patch } : r)));
    }, []);

    const answer = useCallback((ok: boolean) => {
        testerAnswer.current?.(ok);
        testerAnswer.current = null;
        setPrompt(null);
    }, []);

    const runAll = useCallback(async () => {
        setRunning(true);
        setFinishedAt(null);
        setExpanded(null);
        setResults(pending());
        events.current = emptyCounts();

        const ctx: Ctx = {
            events: events.current,
            waitForTester: (text) =>
                new Promise<boolean>((resolve) => {
                    testerAnswer.current = resolve;
                    setPrompt(text);
                }),
            mountChatView: async () => {
                setShowChatView(true);
                for (let i = 0; i < 50 && !chatRef.current; i++) {
                    await sleep(100);
                }
                if (!chatRef.current) {
                    throw new Error('BoostAIChatView did not mount');
                }
                return chatRef.current;
            },
            unmountChatView: () => setShowChatView(false),
            isMounted: () => mounted.current,
        };

        const final: Result[] = [];
        for (const step of STEPS) {
            if (!mounted.current) {
                return;
            }
            const isManual = step.timeoutMs === TESTER_TIMEOUT_MS;
            update(step.id, { status: isManual ? 'WAIT' : 'RUN' });
            const t0 = Date.now();
            let outcome: Outcome;
            try {
                outcome = await withTimeout(step.run(ctx), step.timeoutMs ?? STEP_TIMEOUT_MS);
            } catch (e) {
                outcome = fail(describeError(e));
            }
            if (isManual) {
                answer(false);
            }
            const result: Result = { id: step.id, title: step.title, ms: Date.now() - t0, ...outcome };
            final.push(result);
            update(step.id, result);
        }

        setShowChatView(false);
        await restoreDefaults();
        const stamp = new Date().toISOString();
        setFinishedAt(stamp);
        setRunning(false);
        // One machine-readable line per run: `adb logcat | grep PARITY` / Metro console, diff iOS vs Android.
        console.log(
            '[PARITY]',
            JSON.stringify({
                platform: Platform.OS,
                version: Platform.Version,
                finishedAt: stamp,
                results: final.map(({ id, status, detail, full }) => ({ id, status, detail, full })),
            }),
        );
    }, [answer, update]);

    const counts = results.reduce<Record<string, number>>((acc, r) => {
        acc[r.status] = (acc[r.status] ?? 0) + 1;
        return acc;
    }, {});
    const configFp = results.find((r) => r.id === '03')?.detail || '-';
    const shapeFp = results.find((r) => r.id === '06')?.detail.split(' ')[0] || '-';

    return (
        <View style={styles.container}>
            <View style={styles.header}>
                <Text style={styles.headerLine}>
                    {`${Platform.OS} ${Platform.Version} · ${DOMAIN} · ${LANGUAGE}`}
                </Text>
                <Text style={styles.headerLine}>
                    {`PASS ${counts.PASS ?? 0}  FAIL ${counts.FAIL ?? 0}  INFO ${counts.INFO ?? 0}  SKIP ${
                        counts.SKIP ?? 0
                    }  of ${STEPS.length}${finishedAt ? `  · done ${finishedAt.slice(11, 19)}Z` : ''}`}
                </Text>
                <Text style={styles.headerLine}>{`config ${configFp} · ${shapeFp}`}</Text>
                <TouchableOpacity
                    style={[styles.runBtn, running && styles.runBtnDisabled]}
                    disabled={running}
                    onPress={runAll}>
                    <Text style={styles.runBtnText}>{running ? 'Running…' : 'Run parity suite'}</Text>
                </TouchableOpacity>
            </View>

            {prompt !== null && (
                <View style={styles.prompt}>
                    <Text style={styles.promptText}>{prompt}</Text>
                    <View style={styles.promptRow}>
                        <TouchableOpacity style={[styles.promptBtn, styles.promptPass]} onPress={() => answer(true)}>
                            <Text style={styles.promptBtnText}>PASS</Text>
                        </TouchableOpacity>
                        <TouchableOpacity style={[styles.promptBtn, styles.promptFail]} onPress={() => answer(false)}>
                            <Text style={styles.promptBtnText}>FAIL</Text>
                        </TouchableOpacity>
                    </View>
                </View>
            )}

            {showChatView && (
                <View style={styles.chatBox}>
                    <BoostAIChatView ref={chatRef} style={styles.fill} />
                </View>
            )}

            <ScrollView style={styles.list}>
                {results.map((r) => (
                    <TouchableOpacity
                        key={r.id}
                        activeOpacity={0.7}
                        onPress={() => setExpanded(expanded === r.id ? null : r.id)}>
                        <Text style={[styles.row, statusStyle(r.status)]}>
                            {`${r.status.padEnd(4)} ${r.id} ${r.title}`}
                            {r.detail ? `\n      ${r.detail}` : ''}
                            {r.ms ? `  (${r.ms}ms)` : ''}
                        </Text>
                        {expanded === r.id && r.full ? <Text style={styles.full}>{r.full}</Text> : null}
                    </TouchableOpacity>
                ))}
                <View style={styles.pad} />
            </ScrollView>
        </View>
    );
}

function statusStyle(status: Status) {
    switch (status) {
        case 'PASS':
            return styles.pass;
        case 'FAIL':
            return styles.fail;
        case 'INFO':
            return styles.info;
        case 'RUN':
        case 'WAIT':
            return styles.run;
        default:
            return styles.pending;
    }
}

const mono = Platform.select({ ios: 'Menlo', default: 'monospace' });

const styles = StyleSheet.create({
    container: { flex: 1, backgroundColor: '#0f0f1a' },
    fill: { flex: 1 },
    header: { padding: 8, backgroundColor: '#1a1a2e' },
    headerLine: { color: '#e6e8f0', fontFamily: mono, fontSize: 11 },
    runBtn: {
        marginTop: 6,
        paddingVertical: 8,
        borderRadius: 6,
        alignItems: 'center',
        backgroundColor: '#6C8CFF',
    },
    runBtnDisabled: { backgroundColor: '#3b4470' },
    runBtnText: { color: '#fff', fontWeight: '700' },
    prompt: { padding: 10, backgroundColor: '#3a2f00' },
    promptText: { color: '#ffe08a', fontSize: 13 },
    promptRow: { flexDirection: 'row', marginTop: 8 },
    promptBtn: { flex: 1, paddingVertical: 10, borderRadius: 6, alignItems: 'center', marginHorizontal: 4 },
    promptPass: { backgroundColor: '#1f7a3a' },
    promptFail: { backgroundColor: '#8a1f1f' },
    promptBtnText: { color: '#fff', fontWeight: '700' },
    chatBox: { height: 220, borderWidth: 1, borderColor: '#6C8CFF' },
    list: { flex: 1, paddingHorizontal: 6 },
    row: { fontFamily: mono, fontSize: 10.5, paddingVertical: 2 },
    full: { fontFamily: mono, fontSize: 9.5, color: '#9aa0b5', paddingLeft: 12, paddingBottom: 6 },
    pass: { color: '#5fd38d' },
    fail: { color: '#ff6b6b' },
    info: { color: '#7fb2ff' },
    run: { color: '#ffd166' },
    pending: { color: '#6b7088' },
    pad: { height: 40 },
});

export default ParitySuite;
