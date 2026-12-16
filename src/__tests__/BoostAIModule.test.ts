/**
 * BoostAIModule.ts — the JS wrapper around the `BoostAI` TurboModule.
 *
 * What this layer proves: every public `BoostAI.*` method forwards the right arguments (and the right
 * defaults for omitted optionals) to the native module, returns the native promise unchanged, maps
 * feedback values, and subscribes to the correct `BoostAI:on*` event names.
 * What it cannot prove: anything the native modules do with those arguments (see docs/TESTING.md).
 */
import { AppRegistry, DeviceEventEmitter, Platform } from 'react-native';
import { BoostAI } from '../BoostAIModule';
import BoostAIDefault from '../BoostAIModule';
import * as PublicAPI from '../index';
import type { ChatConfig, FeedbackValue, StartOptions } from '../types';
import { fixtureConfig, fixtureMessage, nativeBoostAI } from './__support__/nativeBoostAIMock';

type AnyFn = (...args: any[]) => any;

/** Calls `BoostAI[method](...args)` without fighting the overloads in a table-driven test. */
const call = (method: string, args: unknown[]) =>
  (BoostAI as unknown as Record<string, AnyFn>)[method](...args);

const native = (method: string) =>
  (nativeBoostAI as unknown as Record<string, jest.Mock>)[method];

describe('module wiring', () => {
  it('resolves the TurboModule by the name "BoostAI"', () => {
    // If the spec ever changed the name, getEnforcing would fall through to RN's registry and throw.
    jest.isolateModules(() => {
      const spec = require('../specs/NativeBoostAI').default;
      expect(spec).toBe(nativeBoostAI);
    });
  });

  it('exports the same singleton as named, default and BoostAIModule export', () => {
    expect(BoostAIDefault).toBe(BoostAI);
    expect(PublicAPI.BoostAI).toBe(BoostAI);
    expect(PublicAPI.BoostAIModule).toBe(BoostAI);
  });

  it('exposes a JS wrapper for every TurboModule method (except emitter bookkeeping)', () => {
    // registerFontName is reached through BoostAI.registerFont(name, string | FontSource)
    const internal = ['addListener', 'removeListeners', 'getConstants', 'registerFontName'];
    const specMethods = Object.keys(nativeBoostAI).filter((k) => !internal.includes(k));
    const wrapperMethods = Object.getOwnPropertyNames(Object.getPrototypeOf(BoostAI));
    const missing = specMethods.filter((m) => !wrapperMethods.includes(m));
    expect(missing).toEqual([]);
  });
});

describe('argument forwarding', () => {
  const config: ChatConfig = {
    chatPanel: {
      header: { filters: { filterValues: ['nb'] } },
      settings: { startLanguage: 'nb-NO' },
    },
  };
  const startOptions: StartOptions = { skipWelcomeMessage: true, filterValues: ['a'] };
  const files = [{ uri: 'file:///tmp/a.txt', name: 'a.txt', type: 'text/plain' }];

  // [wrapper method, wrapper args, expected native args]
  const cases: Array<[string, unknown[], unknown[]]> = [
    ['initialize', ['sdk.boost.ai'], ['sdk.boost.ai']],
    ['setCustomConfig', [config], [config]],
    ['getConfig', [], []],
    ['setLanguageCode', ['nb-NO'], ['nb-NO']],
    ['setUserToken', ['token'], ['token']],
    ['setUserToken', [null], [null]],
    ['setConversationId', ['conv-9'], ['conv-9']],
    ['setConversationId', [null], [null]],
    ['getConversationId', [], []],
    ['setCertificatePinningEnabled', [true], [true]],
    ['setCertificatePinningEnabled', [false], [false]],
    ['registerFont', ['Inter', 2131230720], ['Inter', 2131230720]],
    // Backend setters
    ['setCustomPayload', [{ a: 1, nested: { b: [1, 2] } }], [{ a: 1, nested: { b: [1, 2] } }]],
    ['setCustomPayload', [null], [null]],
    ['setFilterValues', [['a', 'b']], [['a', 'b']]],
    ['setFilterValues', [[]], [[]]],
    ['setFilterValues', [null], [null]],
    ['setReference', ['ref'], ['ref']],
    ['setVanId', [42], [42]],
    ['setSkill', ['billing'], ['billing']],
    ['setSkill', [null], [null]],
    // JS passes milliseconds; ms→s conversion is the native modules' job (iOS SDK takes seconds).
    ['setPollInterval', [2500], [2500]],
    ['setClean', [true], [true]],
    ['setAllowDeleteConversation', [true], [true]],
    ['setAllowAutomaticResetConversationState', [false], [false]],
    ['setMaxInputChars', [300], [300]],
    ['setPrivacyPolicyUrl', ['https://example.com/privacy'], ['https://example.com/privacy']],
    ['setAcceptLanguageHeader', ['nb-NO'], ['nb-NO']],
    ['setAcceptLanguageHeader', [null], [null]],
    // Secure chat
    ['loginEvent', ['user-token'], ['user-token']],
    // Conversation control: omitted options become null, never undefined
    ['start', [], [null]],
    ['start', [undefined], [null]],
    ['start', [startOptions], [startOptions]],
    ['stop', [], []],
    ['resume', [], [null]],
    ['resume', [{ conversationId: 'conv-9' }], [{ conversationId: 'conv-9' }]],
    ['deleteConversation', [], []],
    ['resetConversation', [], []],
    // Messaging
    ['sendMessage', ['Hello'], ['Hello']],
    ['actionButton', ['9761'], ['9761']],
    ['urlButton', ['9762'], ['9762']],
    ['triggerAction', ['1234'], ['1234']],
    ['sendSmartReply', ['yes'], ['yes']],
    ['sendHumanChatMessage', ['hi agent'], ['hi agent']],
    ['clientTyping', ['Hello'], ['Hello']],
    // Feedback
    ['sendConversationFeedback', [1], [1, null]],
    ['sendConversationFeedback', [0, 'meh'], [0, 'meh']],
    ['sendConversationFeedback', [1, ''], [1, null]],
    ['sendConversationFeedback', [5], [1, null]],
    ['sendConversationFeedback', [-1, 'bad'], [0, 'bad']],
    // Human chat
    ['poll', [], []],
    ['pollStop', [], []],
    ['startPolling', [], []],
    ['stopPolling', [], []],
    ['suspendPolling', [], []],
    ['allowPolling', [], []],
    ['isInHumanChat', [], []],
    // Files / download / state
    ['sendFiles', [files], [files, null]],
    ['sendFiles', [files, 'see attached'], [files, 'see attached']],
    ['downloadConversation', [], [null]],
    ['downloadConversation', ['user-token'], ['user-token']],
    ['getMessages', [], []],
    // UI
    ['openChatModal', [], [null, null]],
    ['openChatModal', [config], [config, null]],
    ['openChatModal', [config, { isDialog: false }], [config, { isDialog: false }]],
    ['startPanelConversation', [], [null]],
    ['startPanelConversation', [{ userToken: 't' }], [{ userToken: 't' }]],
    ['setUrlHandling', [{ interceptPatterns: ['^myapp://'] }], [{ interceptPatterns: ['^myapp://'] }]],
    ['setUrlHandling', [null], [null]],
  ];

  it.each(cases)('%s(%j) → native(%j)', (method, args, expected) => {
    call(method, args);
    expect(native(method)).toHaveBeenCalledTimes(1);
    expect(native(method)).toHaveBeenCalledWith(...expected);
  });

  it('delete() is an alias: it calls the native deleteConversation', async () => {
    // The native method is not named `delete`: RN codegen before 0.83 emits a C++ method of that name.
    expect(native('delete')).toBeUndefined();
    await expect(BoostAI.delete()).resolves.toBe(fixtureMessage);
    expect(nativeBoostAI.deleteConversation).toHaveBeenCalledTimes(1);
    expect(nativeBoostAI.deleteConversation).toHaveBeenCalledWith();
  });

  it('passes objects through by reference (no JS-side transformation of config)', () => {
    BoostAI.setCustomConfig(config);
    expect(nativeBoostAI.setCustomConfig.mock.calls[0][0]).toBe(config);
  });
});

describe('return values', () => {
  it('returns the native promise result unchanged', async () => {
    await expect(BoostAI.initialize('sdk.boost.ai')).resolves.toBe(fixtureConfig);
    await expect(BoostAI.getConfig()).resolves.toBe(fixtureConfig);
    await expect(BoostAI.start()).resolves.toBe(fixtureMessage);
    await expect(BoostAI.getConversationId()).resolves.toBe('conv-1');
    await expect(BoostAI.urlButton('1')).resolves.toBeUndefined();
  });

  it('clientTyping resolves {length, maxLength}', async () => {
    await expect(BoostAI.clientTyping('Hello')).resolves.toEqual({ length: 5, maxLength: 110 });
  });

  it('getConversationId may resolve null (no conversation yet)', async () => {
    nativeBoostAI.getConversationId.mockResolvedValueOnce(null);
    await expect(BoostAI.getConversationId()).resolves.toBeNull();
  });

  it('propagates native rejections with code and userInfo intact', async () => {
    const nativeError = Object.assign(new Error('Not in human chat mode'), {
      code: 'E_SEND_SMART_REPLY',
      userInfo: { body: '{"error":"x"}' },
    });
    nativeBoostAI.sendSmartReply.mockRejectedValueOnce(nativeError);
    const rejection = BoostAI.sendSmartReply('yes');
    await expect(rejection).rejects.toBe(nativeError);
    await expect(rejection).rejects.toMatchObject({
      code: 'E_SEND_SMART_REPLY',
      userInfo: { body: '{"error":"x"}' },
    });
  });
});

describe('sendFeedback', () => {
  const mapping: Array<[FeedbackValue, number]> = [
    ['positive', 1],
    ['negative', -1],
    ['remove_positive', 0],
    ['remove_negative', -2],
  ];

  it.each(mapping)('maps "%s" → %d', async (value, code) => {
    await BoostAI.sendFeedback('resp-1', value);
    expect(nativeBoostAI.sendFeedback).toHaveBeenCalledWith('resp-1', code);
  });

  it.each([1, -1, 0, -2])('passes numeric %d through unchanged', async (code) => {
    await BoostAI.sendFeedback('resp-1', code);
    expect(nativeBoostAI.sendFeedback).toHaveBeenCalledWith('resp-1', code);
  });

  it('rejects an unknown string without calling native', async () => {
    await expect(BoostAI.sendFeedback('resp-1', 'thumbs_up' as FeedbackValue)).rejects.toThrow(
      'Invalid feedback value: thumbs_up'
    );
    expect(nativeBoostAI.sendFeedback).not.toHaveBeenCalled();
  });

  it('resolves with the native result', async () => {
    await expect(BoostAI.sendFeedback('resp-1', 'positive')).resolves.toBe(fixtureMessage);
  });

  // BUG (reported, not fixed — src/ is out of scope for the test agent):
  // the wrapper only validates strings. A numeric value outside {1,-1,0,-2} (or an inherited
  // object key such as 'constructor' from untyped JS) is forwarded to native, where each platform
  // handles it differently (reject vs. silently mapped). Remove `.failing` once the wrapper rejects
  // these like it rejects unknown strings.
  it('rejects numeric codes outside {1,-1,0,-2} and inherited keys without calling native', async () => {
    await expect(BoostAI.sendFeedback('resp-1', 5)).rejects.toMatchObject({ code: 'FEEDBACK_ERROR' });
    await expect(BoostAI.sendFeedback('resp-1', 'constructor' as FeedbackValue)).rejects.toMatchObject({
      code: 'FEEDBACK_ERROR',
    });
    expect(nativeBoostAI.sendFeedback).not.toHaveBeenCalled();
  });
});

describe('event listeners', () => {
  const listeners: Array<[keyof typeof BoostAI, string, unknown]> = [
    ['addMessageListener', 'BoostAI:onMessageReceived', { message: fixtureMessage }],
    ['addConfigListener', 'BoostAI:onConfigReceived', { config: fixtureConfig }],
    ['addBackendEventListener', 'BoostAI:onBackendEvent', { type: 'setFilterValues', detail: { filterValue: 'x' } }],
    ['addErrorListener', 'BoostAI:onError', { error: 'boom', code: 'E_X', body: '<html>' }],
    ['addUIEventListener', 'BoostAI:onUIEvent', { event: 'filterValuesChanged', detail: ['a'] }],
    ['addUrlInterceptedListener', 'BoostAI:onUrlIntercepted', { url: 'myapp://orders/42' }],
  ];

  it.each(listeners)('%s subscribes to %s and delivers the payload', (helper, eventName, payload) => {
    const listener = jest.fn();
    const sub = (BoostAI[helper] as AnyFn)(listener);

    expect(nativeBoostAI.addListener).toHaveBeenCalledWith(eventName);
    DeviceEventEmitter.emit(eventName, payload);
    expect(listener).toHaveBeenCalledTimes(1);
    expect(listener).toHaveBeenCalledWith(payload);

    sub.remove();
    expect(nativeBoostAI.removeListeners).toHaveBeenCalledWith(1);
    DeviceEventEmitter.emit(eventName, payload);
    expect(listener).toHaveBeenCalledTimes(1);
  });

  it('does not cross-deliver between event names', () => {
    const onMessage = jest.fn();
    const onConfig = jest.fn();
    const a = BoostAI.addMessageListener(onMessage);
    const b = BoostAI.addConfigListener(onConfig);
    DeviceEventEmitter.emit('BoostAI:onConfigReceived', { config: fixtureConfig });
    expect(onMessage).not.toHaveBeenCalled();
    expect(onConfig).toHaveBeenCalledTimes(1);
    a.remove();
    b.remove();
  });

  it('remove() is idempotent (removeListeners is called once)', () => {
    const sub = BoostAI.addErrorListener(jest.fn());
    sub.remove();
    sub.remove();
    expect(nativeBoostAI.removeListeners).toHaveBeenCalledTimes(1);
  });
});

describe('registerFont sources', () => {
  const setOS = (os: 'ios' | 'android') => {
    Object.defineProperty(Platform, 'OS', { get: () => os, configurable: true });
  };
  afterEach(() => setOS('ios'));

  it('forwards a numeric Android resource id as-is', () => {
    BoostAI.registerFont('brand', 2131230720);
    expect(nativeBoostAI.registerFont).toHaveBeenCalledWith('brand', 2131230720);
    expect(nativeBoostAI.registerFontName).not.toHaveBeenCalled();
  });

  it('registers the iOS PostScript name on iOS', () => {
    setOS('ios');
    BoostAI.registerFont('brand', { android: 'inter_regular', ios: 'Inter-Regular' });
    expect(nativeBoostAI.registerFontName).toHaveBeenCalledWith('brand', 'Inter-Regular');
  });

  it('registers the Android resource name on Android', () => {
    setOS('android');
    BoostAI.registerFont('brand', { android: 'inter_regular', ios: 'Inter-Regular' });
    expect(nativeBoostAI.registerFontName).toHaveBeenCalledWith('brand', 'inter_regular');
  });

  it('uses a plain string on both platforms', () => {
    setOS('android');
    BoostAI.registerFont('brand', 'Inter');
    expect(nativeBoostAI.registerFontName).toHaveBeenCalledWith('brand', 'Inter');
  });

  it('ignores a source without the current platform', () => {
    setOS('ios');
    BoostAI.registerFont('brand', { android: 'inter_regular' });
    expect(nativeBoostAI.registerFontName).not.toHaveBeenCalled();
    expect(nativeBoostAI.registerFont).not.toHaveBeenCalled();
  });
});

describe('setElementRenderer', () => {
  it('registers the component and forwards the matching config', () => {
    const spy = jest.spyOn(AppRegistry, 'registerComponent');
    const Card = () => null;
    BoostAI.setElementRenderer('OrderCard', Card, { jsonTypes: ['order'] });
    expect(spy).toHaveBeenCalledWith('OrderCard', expect.any(Function));
    expect((spy.mock.calls[0][1] as () => unknown)()).toBe(Card);
    expect(nativeBoostAI.setElementRenderer).toHaveBeenCalledWith({ componentName: 'OrderCard', jsonTypes: ['order'] });
    spy.mockRestore();
  });

  it('can point at an already registered component', () => {
    const spy = jest.spyOn(AppRegistry, 'registerComponent');
    BoostAI.setElementRenderer('Existing', null, { elementTypes: ['json', 'html'] });
    expect(spy).not.toHaveBeenCalled();
    expect(nativeBoostAI.setElementRenderer).toHaveBeenCalledWith({ componentName: 'Existing', elementTypes: ['json', 'html'] });
    spy.mockRestore();
  });

  it('clearElementRenderer sends null', () => {
    BoostAI.clearElementRenderer();
    expect(nativeBoostAI.setElementRenderer).toHaveBeenCalledWith(null);
  });
});

describe('setter argument validation', () => {
  let warn: jest.SpyInstance;
  beforeEach(() => {
    warn = jest.spyOn(console, 'warn').mockImplementation(() => {});
  });
  afterEach(() => warn.mockRestore());

  it.each([
    ['setFilterValues', 'notarray'],
    ['setFilterValues', ['a', 1]],
    ['setCustomPayload', 'str'],
    ['setCustomPayload', [1, 2]],
    ['setVanId', '12'],
    ['setVanId', Number.NaN],
    ['setClean', 'yes'],
    ['setLanguageCode', null],
    ['setUrlHandling', 'x'],
  ])('%s(%j) is ignored with a warning instead of reaching native', (method, value) => {
    (BoostAI as unknown as Record<string, (v: unknown) => void>)[method](value);
    expect((nativeBoostAI as unknown as Record<string, jest.Mock>)[method]).not.toHaveBeenCalled();
    expect(warn).toHaveBeenCalledTimes(1);
  });

  it.each([['setUserToken'], ['setFilterValues'], ['setCustomPayload'], ['setUrlHandling']])(
    '%s(undefined) clears like null',
    (method) => {
      (BoostAI as unknown as Record<string, (v: unknown) => void>)[method](undefined);
      expect((nativeBoostAI as unknown as Record<string, jest.Mock>)[method]).toHaveBeenCalledWith(null);
      expect(warn).not.toHaveBeenCalled();
    }
  );
});
