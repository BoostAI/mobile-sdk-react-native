/**
 * Typed jest mock of the `BoostAI` TurboModule (src/specs/NativeBoostAI.ts).
 *
 * The setup file makes `TurboModuleRegistry.getEnforcing('BoostAI')` return `nativeBoostAI`, so the
 * real `BoostAIModule.ts` / hooks / components run against it. Promise methods resolve with the
 * fixtures below by default; override per test with `mockResolvedValueOnce` / `mockRejectedValueOnce`.
 *
 * `clearMocks: true` (jest.config.js) clears recorded calls between tests but keeps these defaults.
 */
import type { Spec } from '../../specs/NativeBoostAI';
import type { APIMessage, ChatConfig } from '../../types';

export const fixtureConfig: ChatConfig = {
  messages: {
    'en-US': { composePlaceholder: 'Type in here', closeWindow: 'Close' },
  },
  chatPanel: {
    header: { title: 'Boost', filters: { filterValues: ['test'] } },
    styling: { primaryColor: '#552A55FF' },
    settings: { startLanguage: 'en-US' },
  },
};

export const fixtureMessage: APIMessage = {
  conversation: {
    id: 'conv-1',
    reference: 'ref-1',
    state: { chatStatus: 'virtual_agent', allowDeleteConversation: true },
  },
  response: {
    id: 'resp-1',
    source: 'bot',
    language: 'en-US',
    elements: [{ type: 'text', payload: { text: 'Hello' } }],
  },
};

export type NativeBoostAIMock = jest.Mocked<Spec>;

const resolves = <T>(value: T) => jest.fn(() => Promise.resolve(value));

export function createNativeBoostAIMock(): NativeBoostAIMock {
  const mock = {
    // Initialization & configuration
    initialize: resolves(fixtureConfig),
    setCustomConfig: resolves(undefined),
    getConfig: resolves(fixtureConfig),
    setLanguageCode: jest.fn(),
    setUserToken: jest.fn(),
    setConversationId: jest.fn(),
    getConversationId: resolves<string | null>('conv-1'),
    setCertificatePinningEnabled: jest.fn(),
    registerFont: jest.fn(),
    // Backend properties
    setCustomPayload: jest.fn(),
    setFilterValues: jest.fn(),
    setReference: jest.fn(),
    setVanId: jest.fn(),
    setSkill: jest.fn(),
    setPollInterval: jest.fn(),
    setClean: jest.fn(),
    setAllowDeleteConversation: jest.fn(),
    setAllowAutomaticResetConversationState: jest.fn(),
    setMaxInputChars: jest.fn(),
    setPrivacyPolicyUrl: jest.fn(),
    setAcceptLanguageHeader: jest.fn(),
    // Secure chat
    loginEvent: resolves(fixtureMessage),
    // Conversation control
    start: resolves(fixtureMessage),
    stop: resolves(fixtureMessage),
    resume: resolves(fixtureMessage),
    deleteConversation: resolves(fixtureMessage),
    resetConversation: jest.fn(),
    // Messaging
    sendMessage: resolves(fixtureMessage),
    actionButton: resolves(fixtureMessage),
    urlButton: resolves(undefined),
    triggerAction: resolves(fixtureMessage),
    sendSmartReply: resolves(fixtureMessage),
    sendHumanChatMessage: resolves(fixtureMessage),
    clientTyping: resolves({ length: 5, maxLength: 110 }),
    // Feedback
    sendFeedback: resolves(fixtureMessage),
    sendConversationFeedback: resolves(fixtureMessage),
    // Human chat
    poll: resolves(fixtureMessage),
    pollStop: resolves(fixtureMessage),
    startPolling: jest.fn(),
    stopPolling: jest.fn(),
    suspendPolling: jest.fn(),
    allowPolling: jest.fn(),
    isInHumanChat: resolves(false),
    registerFontName: jest.fn(),
    setElementRenderer: jest.fn(),
    startPanelConversation: jest.fn(),
    setUrlHandling: jest.fn(),
    // Files / download / state
    sendFiles: resolves(fixtureMessage),
    downloadConversation: resolves({ download: 'transcript' }),
    getMessages: resolves([fixtureMessage]),
    // UI
    openChatModal: jest.fn(),
    // NativeEventEmitter bookkeeping
    addListener: jest.fn(),
    removeListeners: jest.fn(),
    getConstants: jest.fn(() => ({})),
  };
  return mock as unknown as NativeBoostAIMock;
}

/** The singleton instance returned by `TurboModuleRegistry.getEnforcing('BoostAI')` in tests. */
export const nativeBoostAI: NativeBoostAIMock = createNativeBoostAIMock();
