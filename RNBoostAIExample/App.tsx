/**
 * Boost.ai React Native — Feature Test Bench
 *
 * On-device validation harness. Every SDK method is wired to a button grouped
 * by feature area; results and live SDK events stream into the on-screen log so
 * each feature gives a visible pass/fail by tapping — no reliance on the Metro
 * console. Use this to validate existing features and to test each gap as it is
 * brought in.
 */

import React, { useState, useEffect, useRef, useCallback } from 'react';
import {
    ScrollView,
    StatusBar,
    StyleSheet,
    Text,
    TextInput,
    TouchableOpacity,
    View,
    Modal, // Android QA
} from 'react-native';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';
import {
    BoostAI,
    BoostAIChatView,
    BoostAIModalTouchable,
    BoostAIAvatarView,
} from '@boostai/mobile-sdk-react-native';
import type { BoostAIChatViewRef } from '@boostai/mobile-sdk-react-native';
import type { ElementRendererProps } from '@boostai/mobile-sdk-react-native'; // iOS QA
import ParitySuite from './ParitySuite';

const DOMAIN = 'sdk.boost.ai';
const LANGUAGE = 'en-US';

type Tab = 'bench' | 'fullscreen' | 'avatar' | 'parity' | 'androidqa' | 'iosqa';

type LogLevel = 'info' | 'ok' | 'err' | 'event';
interface LogEntry {
    id: number;
    level: LogLevel;
    text: string;
    time: string;
}

let logCounter = 0;

function App(): React.JSX.Element {
    const [activeTab, setActiveTab] = useState<Tab>('bench');
    const [ready, setReady] = useState(false);
    const [log, setLog] = useState<LogEntry[]>([]);
    const logScrollRef = useRef<React.ComponentRef<typeof ScrollView>>(null);
    const chatRef = useRef<BoostAIChatViewRef>(null);

    // Shared inputs used by the feature buttons
    const [msgText, setMsgText] = useState('hello');
    const [actionId, setActionId] = useState('');
    const [numValue, setNumValue] = useState('1');
    const [fileUri, setFileUri] = useState('');

    const append = useCallback((level: LogLevel, text: string) => {
        const now = new Date();
        const time = `${String(now.getHours()).padStart(2, '0')}:${String(
            now.getMinutes(),
        ).padStart(2, '0')}:${String(now.getSeconds()).padStart(2, '0')}`;
        setLog((prev) => {
            const next = [...prev, { id: logCounter++, level, text, time }];
            return next.length > 200 ? next.slice(next.length - 200) : next;
        });
    }, []);

    // Summarize an arbitrary SDK result for the log without flooding it
    const summarize = (value: unknown): string => {
        if (value === null || value === undefined) return String(value);
        if (typeof value === 'string') return value;
        try {
            const json = JSON.stringify(value);
            return json.length > 1500 ? json.slice(0, 1500) + '…' : json;
        } catch {
            return String(value);
        }
    };

    // Wrap a promise-returning SDK call: logs start, then resolve or reject
    const run = useCallback(
        async (label: string, fn: () => unknown) => {
            append('info', `▶ ${label}`);
            try {
                const result = await fn();
                append('ok', `✓ ${label} → ${summarize(result)}`);
            } catch (e: any) {
                append('err', `✗ ${label} → ${e?.message ?? String(e)}`);
            }
        },
        [append],
    );

    useEffect(() => {
        const subs: { remove: () => void }[] = [];

        const init = async () => {
            try {
                append('info', `Initializing SDK (${DOMAIN})…`);
                await BoostAI.initialize(DOMAIN);
                BoostAI.setLanguageCode(LANGUAGE);

                subs.push(
                    BoostAI.addMessageListener((e) =>
                        append('event', `📩 message: ${summarize(e)}`),
                    ),
                );
                subs.push(
                    BoostAI.addConfigListener(() =>
                        append('event', `⚙️ config received`),
                    ),
                );
                subs.push(
                    BoostAI.addBackendEventListener((e) =>
                        append('event', `🔔 backend: ${e.type} detail=${summarize(e.detail)}`),
                    ),
                );
                subs.push(
                    BoostAI.addUIEventListener(({ event, detail }) =>
                        append('event', `🟣 ui: ${event} detail=${summarize(detail)}`),
                    ),
                );
                subs.push(
                    BoostAI.addErrorListener((e) =>
                        append('err', `❌ error: ${summarize(e.error)}`),
                    ),
                );

                setReady(true);
                append('ok', 'SDK initialized');
            } catch (e: any) {
                append('err', `Init failed: ${e?.message ?? String(e)}`);
            }
        };

        init();
        return () => subs.forEach((s) => s.remove());
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, []);

    const num = () => Number(numValue) || 0;

    return (
        <SafeAreaView style={styles.container}>
            <StatusBar barStyle="light-content" />

            <View style={styles.toolbar}>
                <Text style={styles.toolbarTitle}>Boost.ai Test Bench</Text>
                <Text style={styles.toolbarStatus}>
                    {ready ? '● ready' : '○ init…'}
                </Text>
            </View>

            <View style={styles.tabBar}>
                {(['bench', 'fullscreen', 'avatar', 'parity', 'androidqa', 'iosqa'] as Tab[]).map((t) => (
                    <TouchableOpacity
                        key={t}
                        style={[styles.tab, activeTab === t && styles.tabActive]}
                        onPress={() => setActiveTab(t)}>
                        <Text
                            style={[
                                styles.tabText,
                                activeTab === t && styles.tabTextActive,
                            ]}>
                            {t.toUpperCase()}
                        </Text>
                    </TouchableOpacity>
                ))}
            </View>

            {activeTab === 'bench' && (
                <View style={styles.benchContainer}>
                    <ScrollView style={styles.controls}>
                        {/* Shared inputs */}
                        <Section title="Inputs">
                            <Field label="Text (message / smartReply / typing)">
                                <TextInput
                                    style={styles.input}
                                    value={msgText}
                                    onChangeText={setMsgText}
                                    placeholder="message text"
                                    placeholderTextColor="#888"
                                />
                            </Field>
                            <Field label="ID (action / url / trigger / feedback id)">
                                <TextInput
                                    style={styles.input}
                                    value={actionId}
                                    onChangeText={setActionId}
                                    placeholder="action / message id"
                                    placeholderTextColor="#888"
                                    autoCapitalize="none"
                                />
                            </Field>
                            <Field label="Number (feedback value / rating)">
                                <TextInput
                                    style={styles.input}
                                    value={numValue}
                                    onChangeText={setNumValue}
                                    placeholder="1"
                                    placeholderTextColor="#888"
                                    keyboardType="numbers-and-punctuation"
                                />
                            </Field>
                            <Field label="File URI (sendFiles)">
                                <TextInput
                                    style={styles.input}
                                    value={fileUri}
                                    onChangeText={setFileUri}
                                    placeholder="file:///… or content://…"
                                    placeholderTextColor="#888"
                                    autoCapitalize="none"
                                />
                            </Field>
                        </Section>

                        <Section title="Lifecycle">
                            <Btn label="getConfig" onPress={() => run('getConfig', () => BoostAI.getConfig())} />
                            <Btn label="start" onPress={() => run('start', () => BoostAI.start())} />
                            <Btn label="stop" onPress={() => run('stop', () => BoostAI.stop())} />
                            <Btn label="resume" onPress={() => run('resume', () => BoostAI.resume())} />
                            <Btn label="delete" onPress={() => run('delete', () => BoostAI.delete())} />
                            <Btn label="resetConversation" onPress={() => run('resetConversation', () => BoostAI.resetConversation())} />
                            <Btn label="getConversationId" onPress={() => run('getConversationId', () => BoostAI.getConversationId())} />
                            <Btn label="setConversationId(ID)" onPress={() => run('setConversationId', () => BoostAI.setConversationId(actionId || null))} />
                        </Section>

                        <Section title="Messaging">
                            <Btn label="sendMessage(Text)" onPress={() => run('sendMessage', () => BoostAI.sendMessage(msgText))} />
                            <Btn label="actionButton(ID)" onPress={() => run('actionButton', () => BoostAI.actionButton(actionId))} />
                            <Btn label="urlButton(ID)" onPress={() => run('urlButton', () => BoostAI.urlButton(actionId))} />
                            <Btn label="triggerAction(ID)" onPress={() => run('triggerAction', () => BoostAI.triggerAction(actionId))} />
                            <Btn label="sendSmartReply(Text)" onPress={() => run('sendSmartReply', () => BoostAI.sendSmartReply(msgText))} />
                            <Btn label="sendHumanChatMessage(Text)" onPress={() => run('sendHumanChatMessage', () => BoostAI.sendHumanChatMessage(msgText))} />
                            <Btn label="clientTyping(Text)" onPress={() => run('clientTyping', () => BoostAI.clientTyping(msgText))} />
                        </Section>

                        <Section title="Feedback">
                            <Btn label="sendFeedback(ID, Num)" onPress={() => run('sendFeedback', () => BoostAI.sendFeedback(actionId, num()))} />
                            <Btn label="sendConversationFeedback(Num, Text)" onPress={() => run('sendConversationFeedback', () => BoostAI.sendConversationFeedback(num(), msgText))} />
                        </Section>

                        <Section title="Human chat">
                            <Btn label="poll" onPress={() => run('poll', () => BoostAI.poll())} />
                            <Btn label="pollStop" onPress={() => run('pollStop', () => BoostAI.pollStop())} />
                        </Section>

                        <Section title="File upload">
                            <Btn label="sendFiles(File URI)" onPress={() => run('sendFiles', () => BoostAI.sendFiles(fileUri ? [{ uri: fileUri }] : [], msgText))} />
                        </Section>

                        <Section title="Config & identity">
                            <Btn label="setLanguageCode(en-US)" onPress={() => run('setLanguageCode', () => BoostAI.setLanguageCode(LANGUAGE))} />
                            <Btn label="setUserToken(Text)" onPress={() => run('setUserToken', () => BoostAI.setUserToken(msgText || null))} />
                            <Btn label="setCertificatePinningEnabled(true)" onPress={() => run('setCertificatePinningEnabled', () => BoostAI.setCertificatePinningEnabled(true))} />
                            <Btn label="setCustomConfig(primaryColor)" onPress={() => run('setCustomConfig', () => BoostAI.setCustomConfig({ chatPanel: { styling: { primaryColor: '#D32F2F', contrastColor: '#FFFFFF' } } }))} />
                        </Section>

                        <Section title="Start options">
                            <Btn label="start({skipWelcomeMessage:true})" onPress={() => run('start(skipWelcome)', () => BoostAI.start({ skipWelcomeMessage: true }))} />
                            <Btn label="start({filterValues:['stian']})" onPress={() => run('start(filterValues)', () => BoostAI.start({ filterValues: ['stian'] }))} />
                            <Btn label="start({triggerAction:ID})" onPress={() => run('start(triggerAction)', () => BoostAI.start({ triggerAction: Number(actionId) || 0 }))} />
                            <Btn label="start({customPayload})" onPress={() => run('start(customPayload)', () => BoostAI.start({ customPayload: { source: 'rn-bench', ts: Date.now() } }))} />
                        </Section>

                        <Section title="Backend setters">
                            <Btn label="setCustomPayload({source})" onPress={() => run('setCustomPayload', () => BoostAI.setCustomPayload({ source: 'rn-bench' }))} />
                            <Btn label="setFilterValues(['stian'])" onPress={() => run('setFilterValues', () => BoostAI.setFilterValues(['stian']))} />
                            <Btn label="setReference(Text)" onPress={() => run('setReference', () => BoostAI.setReference(msgText))} />
                            <Btn label="setVanId(42)" onPress={() => run('setVanId', () => BoostAI.setVanId(42))} />
                            <Btn label="setSkill(Text)" onPress={() => run('setSkill', () => BoostAI.setSkill(msgText || null))} />
                            <Btn label="setPollInterval(3000)" onPress={() => run('setPollInterval', () => BoostAI.setPollInterval(3000))} />
                            <Btn label="setClean(true)" onPress={() => run('setClean', () => BoostAI.setClean(true))} />
                            <Btn label="setAllowDeleteConversation(true)" onPress={() => run('setAllowDeleteConversation', () => BoostAI.setAllowDeleteConversation(true))} />
                            <Btn label="setAllowAutomaticResetConversationState(false)" onPress={() => run('setAllowAutomaticResetConversationState', () => BoostAI.setAllowAutomaticResetConversationState(false))} />
                            <Btn label="setMaxInputChars(200)" onPress={() => run('setMaxInputChars', () => BoostAI.setMaxInputChars(200))} />
                            <Btn label="setPrivacyPolicyUrl(boost.ai)" onPress={() => run('setPrivacyPolicyUrl', () => BoostAI.setPrivacyPolicyUrl('https://boost.ai'))} />
                            <Btn label="setAcceptLanguageHeader(en-US)" onPress={() => run('setAcceptLanguageHeader', () => BoostAI.setAcceptLanguageHeader('en-US'))} />
                        </Section>

                        <Section title="Secure chat">
                            <Btn label="loginEvent(Text as token)" onPress={() => run('loginEvent', () => BoostAI.loginEvent(msgText))} />
                        </Section>

                        <Section title="Download & state">
                            <Btn label="downloadConversation" onPress={() => run('downloadConversation', () => BoostAI.downloadConversation())} />
                            <Btn label="getMessages" onPress={() => run('getMessages', async () => { const m = await BoostAI.getMessages(); return `${m.length} messages`; })} />
                        </Section>

                        <Section title="UI">
                            <Btn label="openChatModal" onPress={() => run('openChatModal', () => BoostAI.openChatModal())} />
                        </Section>

                        {/* ---- iOS parity checks (SDK 1.3) — usable on both platforms ---- */}
                        <Section title="Parity checks (iOS)">
                            <Btn label="resume({conversationId: current})" onPress={() => run('resume(conversationId)', async () => BoostAI.resume({ conversationId: (await BoostAI.getConversationId()) ?? undefined }))} />
                            <Btn label="setFilterValues(null)" onPress={() => run('setFilterValues(null)', () => BoostAI.setFilterValues(null))} />
                            <Btn label="setCustomConfig(await getConfig())" onPress={() => run('config round-trip', async () => BoostAI.setCustomConfig(await BoostAI.getConfig()))} />
                            <Btn label="customConfig filterValues+startLanguage → start" onPress={() => run('customConfig start', async () => { await BoostAI.setCustomConfig({ chatPanel: { header: { filters: { filterValues: ['stian'] } }, settings: { startLanguage: 'no-NO' } } }); return BoostAI.start(); })} />
                        </Section>
                        {/* ---- end iOS parity checks ---- */}

                        <View style={styles.scrollPad} />
                    </ScrollView>

                    {/* Live log */}
                    <View style={styles.logPanel}>
                        <View style={styles.logHeader}>
                            <Text style={styles.logTitle}>Log</Text>
                            <TouchableOpacity onPress={() => setLog([])}>
                                <Text style={styles.logClear}>clear</Text>
                            </TouchableOpacity>
                        </View>
                        <ScrollView
                            ref={logScrollRef}
                            style={styles.logScroll}
                            onContentSizeChange={() =>
                                logScrollRef.current?.scrollToEnd({ animated: true })
                            }>
                            {log.map((e) => (
                                <Text key={e.id} style={[styles.logLine, logStyle(e.level)]}>
                                    {e.time}  {e.text}
                                </Text>
                            ))}
                        </ScrollView>
                    </View>
                </View>
            )}

            {activeTab === 'fullscreen' && (
                <View style={styles.fill}>
                    <View style={styles.cmdBar}>
                        {([
                            ['close', () => chatRef.current?.close()],
                            ['showSettings', () => chatRef.current?.showSettings()],
                            ['hideSettings', () => chatRef.current?.hideSettings()],
                            ['showFeedback', () => chatRef.current?.showFeedback()],
                            ['hideFeedback', () => chatRef.current?.hideFeedback()],
                        ] as [string, () => void][]).map(([label, fn]) => (
                            <TouchableOpacity
                                key={label}
                                style={styles.cmdBtn}
                                onPress={() => {
                                    append('info', `▶ chatView.${label}()`);
                                    fn();
                                }}>
                                <Text style={styles.cmdBtnText}>{label}</Text>
                            </TouchableOpacity>
                        ))}
                    </View>
                    <BoostAIChatView ref={chatRef} style={styles.fill} />
                </View>
            )}

            {activeTab === 'avatar' && (
                <View style={styles.fill}>
                    <Text style={styles.avatarHint}>
                        BoostAIModalTouchable (JS FAB, top) + BoostAIAvatarView (native AgentAvatarFragment, fills area, avatar bottom-right)
                    </Text>
                    <View style={styles.avatarRow}>
                        <BoostAIModalTouchable style={styles.fab} activeOpacity={0.8}>
                            <View style={styles.fabInner}>
                                <Text style={styles.fabText}>💬</Text>
                            </View>
                        </BoostAIModalTouchable>
                    </View>
                    <BoostAIAvatarView
                        avatarImageResource="ic_launcher"
                        style={styles.fill}
                    />
                </View>
            )}

            {activeTab === 'parity' && <ParitySuite />}
            {activeTab === 'androidqa' && <AndroidQA />}
            {activeTab === 'iosqa' && <IOSQA />}
        </SafeAreaView>
    );
}

// ---- Small presentational helpers (keep markup readable) ----

function Section({ title, children }: { title: string; children: React.ReactNode }) {
    return (
        <View style={styles.section}>
            <Text style={styles.sectionTitle}>{title}</Text>
            <View style={styles.sectionBody}>{children}</View>
        </View>
    );
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
    return (
        <View style={styles.field}>
            <Text style={styles.fieldLabel}>{label}</Text>
            {children}
        </View>
    );
}

function Btn({ label, onPress }: { label: string; onPress: () => void }) {
    return (
        <TouchableOpacity style={styles.btn} onPress={onPress} activeOpacity={0.7}>
            <Text style={styles.btnText}>{label}</Text>
        </TouchableOpacity>
    );
}

function logStyle(level: LogLevel) {
    switch (level) {
        case 'ok':
            return styles.logOk;
        case 'err':
            return styles.logErr;
        case 'event':
            return styles.logEvent;
        default:
            return styles.logInfo;
    }
}

const styles = StyleSheet.create({
    container: { flex: 1, backgroundColor: '#0f0f1e' },
    fill: { flex: 1 },
    cmdBar: {
        flexDirection: 'row',
        flexWrap: 'wrap',
        gap: 4,
        padding: 6,
        backgroundColor: '#1a1a2e',
    },
    cmdBtn: {
        backgroundColor: '#242442',
        borderRadius: 5,
        paddingVertical: 6,
        paddingHorizontal: 8,
        borderWidth: 1,
        borderColor: '#34345a',
    },
    cmdBtnText: { color: '#dfe3f5', fontSize: 11, fontWeight: '500' },
    toolbar: {
        height: 52,
        backgroundColor: '#1a1a2e',
        flexDirection: 'row',
        alignItems: 'center',
        justifyContent: 'space-between',
        paddingHorizontal: 16,
    },
    toolbarTitle: { color: '#fff', fontSize: 18, fontWeight: '700' },
    toolbarStatus: { color: '#7CFC9B', fontSize: 13 },
    tabBar: { flexDirection: 'row', backgroundColor: '#1a1a2e' },
    tab: {
        flex: 1,
        height: 40,
        alignItems: 'center',
        justifyContent: 'center',
        borderBottomWidth: 2,
        borderBottomColor: 'transparent',
    },
    tabActive: { borderBottomColor: '#6C8CFF' },
    tabText: { color: '#9aa0b5', fontSize: 13, fontWeight: '600' },
    tabTextActive: { color: '#fff' },

    benchContainer: { flex: 1 },
    controls: { flex: 1, paddingHorizontal: 12 },
    scrollPad: { height: 24 },

    section: { marginTop: 14 },
    sectionTitle: {
        color: '#6C8CFF',
        fontSize: 12,
        fontWeight: '700',
        textTransform: 'uppercase',
        letterSpacing: 0.5,
        marginBottom: 6,
    },
    sectionBody: { gap: 6 },

    field: { marginBottom: 8 },
    fieldLabel: { color: '#9aa0b5', fontSize: 11, marginBottom: 3 },
    input: {
        backgroundColor: '#1c1c30',
        color: '#fff',
        borderRadius: 6,
        paddingHorizontal: 10,
        paddingVertical: 8,
        fontSize: 14,
        borderWidth: 1,
        borderColor: '#2c2c44',
    },

    btn: {
        backgroundColor: '#242442',
        borderRadius: 6,
        paddingVertical: 10,
        paddingHorizontal: 12,
        borderWidth: 1,
        borderColor: '#34345a',
    },
    btnText: { color: '#dfe3f5', fontSize: 13, fontWeight: '500' },

    logPanel: {
        height: 200,
        backgroundColor: '#08080f',
        borderTopWidth: 1,
        borderTopColor: '#2c2c44',
    },
    logHeader: {
        flexDirection: 'row',
        justifyContent: 'space-between',
        alignItems: 'center',
        paddingHorizontal: 12,
        paddingVertical: 6,
    },
    logTitle: { color: '#9aa0b5', fontSize: 12, fontWeight: '700' },
    logClear: { color: '#6C8CFF', fontSize: 12 },
    logScroll: { flex: 1, paddingHorizontal: 12 },
    logLine: { fontSize: 11, fontFamily: 'monospace', marginBottom: 2 },
    logInfo: { color: '#9aa0b5' },
    logOk: { color: '#7CFC9B' },
    logErr: { color: '#FF7C8A' },
    logEvent: { color: '#FFD479' },

    avatarContainer: {
        flex: 1,
        justifyContent: 'flex-end',
        alignItems: 'flex-end',
        padding: 24,
    },
    avatarHint: { color: '#9aa0b5', fontSize: 11, padding: 10 },
    avatarRow: { alignItems: 'flex-end', padding: 16 },
    fab: { borderRadius: 32, elevation: 6 },
    fabInner: {
        width: 64,
        height: 64,
        borderRadius: 32,
        backgroundColor: '#6C8CFF',
        justifyContent: 'center',
        alignItems: 'center',
    },
    fabText: { fontSize: 28 },
    // iOS QA
    iosQAElement: { padding: 10, borderRadius: 8, backgroundColor: '#E8F0FE', borderWidth: 1, borderColor: '#1a73e8' },
    iosQAElementTitle: { fontWeight: '700', color: '#1a1a2e' },
    iosQAElementText: { marginTop: 4, color: '#333', fontSize: 12 },
    iosQAElementButton: { marginTop: 8, paddingVertical: 8, paddingHorizontal: 10, borderRadius: 6, backgroundColor: '#1a73e8', alignSelf: 'flex-start' },
    iosQAAvatar: { width: 60, height: 60, alignSelf: 'flex-end', margin: 8 },
});

// ==================== Android QA (Android wrapper validation) ====================
// Manual, tap-to-run checks for the Android native layer. Results go to the on-screen list and to
// logcat (tag ReactNativeJS, prefix [AndroidQA]). Nothing here runs automatically.
const QA_FILE = 'file:///data/data/com.rnboostaiexample/files/qa.txt';
const QA_MARKETS = {
    se: { filterValues: ['qa-se'], startLanguage: 'sv-SE' },
    no: { filterValues: ['qa-no'], startLanguage: 'no-NO' },
};

function AndroidQA(): React.JSX.Element {
    const [lines, setLines] = useState<string[]>([]);
    const [chatViews, setChatViews] = useState(0);
    const [modalChat, setModalChat] = useState(false);
    const [avatar, setAvatar] = useState<string | null>(null);
    const refs = [useRef<BoostAIChatViewRef>(null), useRef<BoostAIChatViewRef>(null)];

    const qa = useCallback((text: string) => {
        console.log(`[AndroidQA] ${text}`);
        setLines((prev) => [...prev.slice(-40), text]);
    }, []);
    const show = (v: unknown) => (typeof v === 'string' ? v : JSON.stringify(v)?.slice(0, 400));
    const run = async (label: string, fn: () => unknown) => {
        try {
            qa(`✓ ${label} → ${show(await fn())}`);
        } catch (e: any) {
            qa(`✗ ${label} → ${e?.code ?? ''} ${e?.message} ${e?.userInfo ? show(e.userInfo) : ''}`);
        }
    };

    useEffect(() => {
        const subs = [
            BoostAI.addUIEventListener((e) => qa(`ui ${e.event} detail=${show(e.detail)}`)),
            BoostAI.addErrorListener((e) => qa(`onError ${show(e)}`)),
            BoostAI.addBackendEventListener((e) => qa(`backend ${e.type} detail=${show(e.detail)}`)),
        ];
        return () => subs.forEach((s) => s.remove());
    }, [qa]);

    const lastBotResponseId = async () => {
        const msgs = await BoostAI.getMessages();
        const ids = msgs.flatMap((m) => [m.response, ...(m.responses ?? [])])
            .filter((r) => r && r.source === 'bot' && r.id).map((r) => r!.id as string);
        if (!ids.length) throw new Error('no bot response yet — start a conversation first');
        return ids[ids.length - 1];
    };
    const market = async (key: keyof typeof QA_MARKETS) => {
        const m = QA_MARKETS[key];
        const config = { chatPanel: { header: { filters: { filterValues: m.filterValues } }, settings: { startLanguage: m.startLanguage } } };
        BoostAI.setFilterValues(null);
        await BoostAI.setCustomConfig(config);
        BoostAI.resetConversation();
        BoostAI.openChatModal(config);
        return config;
    };
    const B = ({ label, fn }: { label: string; fn: () => unknown }) => (
        <TouchableOpacity style={styles.cmdBtn} onPress={() => run(label, fn)}>
            <Text style={styles.cmdBtnText}>{label}</Text>
        </TouchableOpacity>
    );

    return (
        <View style={styles.fill}>
            <View style={styles.cmdBar}>
                <B label="chatViews 0" fn={() => setChatViews(0)} />
                <B label="chatViews 1" fn={() => setChatViews(1)} />
                <B label="chatViews 2" fn={() => setChatViews(2)} />
                <B label="close #1" fn={() => refs[0].current?.close()} />
                <B label="showSettings #2" fn={() => refs[1].current?.showSettings()} />
                <B label="RN Modal chat" fn={() => setModalChat(true)} />
                <B label="avatar on/swap/off" fn={() => setAvatar((a) => (a === null ? 'ic_launcher' : a === 'ic_launcher' ? 'ic_launcher_round' : null))} />
                <B label="setCustomConfig(nulls)" fn={() => BoostAI.setCustomConfig({ chatPanel: { header: { title: null, hideMenuButton: null }, styling: { primaryColor: '#2E7D32', hideAvatar: null }, settings: { fileExpirationSeconds: null, startLanguage: null } } } as any)} />
                <B label="openChatModal(nulls)" fn={() => BoostAI.openChatModal({ chatPanel: { header: { title: 'QA nulls' }, styling: { primaryColor: '#2E7D32', hideAvatar: null }, settings: { startTriggerActionId: null } } } as any)} />
                <B label="openChatModal(invalid)" fn={() => BoostAI.openChatModal({ chatPanel: { settings: { fileExpirationSeconds: 'abc' } } } as any)} />
                <B label="market SE" fn={() => market('se')} />
                <B label="market NO" fn={() => market('no')} />
                <B label="feedback 1,-1,0,-2,5" fn={async () => { const id = await lastBotResponseId(); for (const v of [1, -1, 0, -2, 5]) { await run(`sendFeedback(${id}, ${v})`, () => BoostAI.sendFeedback(id, v).then(() => 'ok')); } return id; }} />
                <B label="start(customPayload nums)" fn={() => BoostAI.start({ customPayload: { int: 5, neg: -3, big: 12345678901, frac: 1.5, nested: { list: [1, 2.5] } } }).then((r) => r.conversation?.id)} />
                <B label="urlButton(first ext link)" fn={async () => { const msgs = await BoostAI.getMessages(); const link = msgs.flatMap((m) => [m.response, ...(m.responses ?? [])]).flatMap((r) => r?.elements ?? []).flatMap((e) => e.payload.links ?? []).find((l) => l.type === 'external_link'); if (!link) throw new Error('no external link in conversation'); return BoostAI.urlButton(link.id).then(() => `resolved for ${link.id}`); }} />
                <B label="initialize(other)→convId" fn={async () => { const before = await BoostAI.getConversationId(); try { await BoostAI.initialize('example.invalid'); } catch (e: any) { qa(`initialize(example.invalid) rejected: ${e?.message}`); } const after = await BoostAI.getConversationId(); await BoostAI.initialize(DOMAIN); return { before, after }; }} />
                <B label="sendFiles(2, same name)" fn={() => BoostAI.sendFiles([{ uri: QA_FILE, name: 'dir/qa.txt' }, { uri: QA_FILE, name: 'dir/qa.txt' }], 'qa files').then((r) => r.conversation?.id)} />
                <B label="clear" fn={() => setLines([])} />
            </View>
            {chatViews > 0 && <BoostAIChatView ref={refs[0]} style={styles.fill} />}
            {chatViews > 1 && <BoostAIChatView ref={refs[1]} style={styles.fill} />}
            {avatar !== null && <BoostAIAvatarView avatarImageResource={avatar} style={{ height: 120 }} />}
            <Modal visible={modalChat} animationType="slide" onRequestClose={() => setModalChat(false)}>
                <View style={styles.cmdBar}>
                    <B label="close RN Modal" fn={() => setModalChat(false)} />
                </View>
                <BoostAIChatView style={styles.fill} />
            </Modal>
            <ScrollView style={{ maxHeight: chatViews > 0 ? 120 : undefined }}>
                {lines.map((l, i) => (
                    <Text key={i} style={[styles.logLine, styles.logEvent]}>{l}</Text>
                ))}
            </ScrollView>
        </View>
    );
}
// ==================== end Android QA ====================

// ==================== iOS QA (iOS wrapper validation) ====================
// Manual, tap-to-run checks for the iOS native layer: element renderer, embedded header / isDialog /
// startConversationOnLoad, modal options, URL handling. Results go to the on-screen list and the
// Metro log (prefix [iOSQA]). Nothing here runs automatically; the tab also exposes its controls on
// `globalThis.__iosqa` so the checks can be driven from a debugger (CDP).
const iosQALog: { fn: (text: string) => void } = { fn: (text) => console.log(`[iOSQA] ${text}`) };

/** Test component for BoostAI.setElementRenderer: shows what it received and can call the SDK. */
function IOSQAElement({ element, responseId, isClient }: ElementRendererProps): React.JSX.Element {
    const json = (element.payload.json ?? {}) as { template?: string; type?: string; elements?: { title?: string }[] };
    const [sent, setSent] = useState<string | null>(null);
    return (
        <View style={styles.iosQAElement}>
            <Text style={styles.iosQAElementTitle}>RN element · {element.type} · {json.template ?? json.type ?? '?'}</Text>
            <Text style={styles.iosQAElementText}>
                {(json.elements ?? []).map((e) => e.title).join(' · ') || JSON.stringify(element.payload).slice(0, 80)}
            </Text>
            <Text style={styles.iosQAElementText}>responseId={String(responseId)} isClient={String(isClient)}</Text>
            <TouchableOpacity
                style={styles.iosQAElementButton}
                onPress={() => {
                    iosQALog.fn('element button → sendMessage');
                    BoostAI.sendMessage('hello from RN element').then(
                        (r) => { setSent('sent ✓'); iosQALog.fn(`element sendMessage ok ${r.conversation?.id}`); },
                        (e) => { setSent(`failed ${e?.code}`); iosQALog.fn(`element sendMessage failed ${e?.code} ${e?.message}`); },
                    );
                }}>
                <Text style={styles.cmdBtnText}>{sent ?? 'sendMessage from RN'}</Text>
            </TouchableOpacity>
        </View>
    );
}

function IOSQA(): React.JSX.Element {
    const [lines, setLines] = useState<string[]>([]);
    const [embedded, setEmbedded] = useState(false);
    const [showHeader, setShowHeader] = useState(true);
    const [isDialog, setIsDialog] = useState(false);
    const [startOnLoad, setStartOnLoad] = useState(true);
    const [avatar, setAvatar] = useState(false);

    const qa = useCallback((text: string) => {
        console.log(`[iOSQA] ${text}`);
        setLines((prev) => [...prev.slice(-40), text]);
    }, []);
    const show = (v: unknown) => (typeof v === 'string' ? v : JSON.stringify(v)?.slice(0, 300));
    const run = async (label: string, fn: () => unknown) => {
        try {
            qa(`✓ ${label} → ${show(await fn())}`);
        } catch (e: any) {
            qa(`✗ ${label} → ${e?.code ?? ''} ${e?.message}`);
        }
    };

    const linesRef = useRef<string[]>([]);
    linesRef.current = lines;

    useEffect(() => {
        iosQALog.fn = qa;
        (globalThis as any).__iosqa = { setEmbedded, setShowHeader, setIsDialog, setStartOnLoad, setAvatar, lines: () => linesRef.current };
        const subs = [
            BoostAI.addUIEventListener((e) => qa(`ui ${e.event} detail=${show(e.detail)}`)),
            BoostAI.addUrlInterceptedListener((e) => qa(`urlIntercepted ${e.url}`)),
            BoostAI.addErrorListener((e) => qa(`onError ${show(e)}`)),
        ];
        return () => {
            iosQALog.fn = (text) => console.log(`[iOSQA] ${text}`);
            delete (globalThis as any).__iosqa;
            subs.forEach((s) => s.remove());
        };
    }, [qa]);
    const B = ({ label, fn }: { label: string; fn: () => unknown }) => (
        <TouchableOpacity style={styles.cmdBtn} onPress={() => run(label, fn)}>
            <Text style={styles.cmdBtnText}>{label}</Text>
        </TouchableOpacity>
    );

    return (
        <View style={styles.fill}>
            <View style={styles.cmdBar}>
                <B label="renderer json" fn={() => BoostAI.setElementRenderer('IOSQAElement', IOSQAElement)} />
                <B label="renderer jsonTypes=[order]" fn={() => BoostAI.setElementRenderer('IOSQAElement', IOSQAElement, { jsonTypes: ['order'] })} />
                <B label="renderer off" fn={() => BoostAI.clearElementRenderer()} />
                <B label="url intercept vg.no" fn={() => BoostAI.setUrlHandling({ interceptPatterns: ['^https?://(www\\.)?vg\\.no'] })} />
                <B label="url system browser" fn={() => BoostAI.setUrlHandling({ openInSystemBrowser: true })} />
                <B label="url default" fn={() => BoostAI.setUrlHandling(null)} />
                <B label="modal" fn={() => BoostAI.openChatModal()} />
                <B label="modal !dialog" fn={() => BoostAI.openChatModal(undefined, { isDialog: false })} />
                <B label="modal !start" fn={() => BoostAI.openChatModal(undefined, { startConversationOnLoad: false })} />
                <B label="startPanelConversation" fn={() => BoostAI.startPanelConversation({ customPayload: { qa: 'ios' } })} />
                <B label={`embedded ${embedded ? 'off' : 'on'}`} fn={() => setEmbedded((v) => !v)} />
                <B label={`header ${showHeader ? 'hide' : 'show'}`} fn={() => setShowHeader((v) => !v)} />
                <B label={`dialog ${isDialog ? 'off' : 'on'}`} fn={() => setIsDialog((v) => !v)} />
                <B label={`startOnLoad ${startOnLoad ? 'off' : 'on'}`} fn={() => setStartOnLoad((v) => !v)} />
                <B label={`avatar ${avatar ? 'off' : 'on'}`} fn={() => setAvatar((v) => !v)} />
                <B label="clear" fn={() => setLines([])} />
            </View>
            {embedded && (
                <BoostAIChatView
                    style={styles.fill}
                    showHeader={showHeader}
                    isDialog={isDialog}
                    startConversationOnLoad={startOnLoad}
                />
            )}
            {avatar && <BoostAIAvatarView startConversationOnLoad={startOnLoad} style={styles.iosQAAvatar} />}
            <ScrollView style={{ maxHeight: embedded ? 110 : undefined }}>
                {lines.map((l, i) => (
                    <Text key={i} style={[styles.logLine, styles.logEvent]}>{l}</Text>
                ))}
            </ScrollView>
        </View>
    );
}
// ==================== end iOS QA ====================

export default function AppWithSafeArea(): React.JSX.Element {
    return (
        <SafeAreaProvider>
            <App />
        </SafeAreaProvider>
    );
}
