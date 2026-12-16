/**
 * React Native Boost.ai SDK
 * JavaScript wrapper for TurboModule
 */

import { AppRegistry, NativeEventEmitter, EmitterSubscription, Platform } from 'react-native';
import type { ComponentType } from 'react';
import NativeBoostAI from './specs/NativeBoostAI';
import type {
  ChatConfig,
  APIMessage,
  MessageReceivedEvent,
  ConfigReceivedEvent,
  BackendEvent,
  ErrorEvent,
  UIEvent,
  ClientTyping,
  StartOptions,
  ResumeOptions,
  FeedbackValue,
  FileToSend,
  FontSource,
  ElementRendererConfig,
  ElementRendererProps,
  ChatModalOptions,
  PanelStartOptions,
  UrlHandlingConfig,
  UrlInterceptedEvent,
} from './types';

/** Numeric feedback codes understood by both native modules. */
const FEEDBACK_VALUE_CODES: Record<FeedbackValue, number> = {
  positive: 1,
  negative: -1,
  remove_positive: 0,
  remove_negative: -2,
};
const VALID_FEEDBACK_CODES = new Set(Object.values(FEEDBACK_VALUE_CODES));

// Use TurboModule directly
const BoostAIModuleNative = NativeBoostAI;

/** Payload of each native event, so `addListener` checks the listener's parameter type. */
type BoostAIEventMap = {
  'BoostAI:onMessageReceived': [MessageReceivedEvent];
  'BoostAI:onConfigReceived': [ConfigReceivedEvent];
  'BoostAI:onBackendEvent': [BackendEvent];
  'BoostAI:onError': [ErrorEvent];
  'BoostAI:onUIEvent': [UIEvent];
  'BoostAI:onUrlIntercepted': [UrlInterceptedEvent];
};

// Event emitter for native events
const eventEmitter = new NativeEventEmitter<BoostAIEventMap>(BoostAIModuleNative as any);

type ArgKind = 'string' | 'string?' | 'number' | 'boolean' | 'object?' | 'stringArray?';

/**
 * Setters are fire-and-forget. The native modules type-check their arguments differently (Android's
 * generated code throws synchronously on a wrong type, iOS ignores it), so check here and ignore a wrong
 * type with a warning on both platforms.
 */
function isValidArg(method: string, value: unknown, kind: ArgKind): boolean {
  const nullable = kind.endsWith('?');
  const base = nullable ? kind.slice(0, -1) : kind;
  let ok: boolean;
  if (value === null || value === undefined) {
    ok = nullable; // undefined is forwarded as null
  } else if (base === 'object') {
    ok = typeof value === 'object' && !Array.isArray(value);
  } else if (base === 'stringArray') {
    ok = Array.isArray(value) && value.every((v) => typeof v === 'string');
  } else if (base === 'number') {
    ok = typeof value === 'number' && Number.isFinite(value);
  } else {
    ok = typeof value === base;
  }
  if (!ok) {
    console.warn(`[BoostAI] ${method}: ignoring invalid argument ${JSON.stringify(value)} (expected ${kind})`);
  }
  return ok;
}

/**
 * Boost.ai SDK for React Native
 */
class BoostAIModuleClass {
  // ==================== Event Listeners ====================

  /**
   * Add listener for message received events
   */
  addMessageListener(listener: (event: MessageReceivedEvent) => void): EmitterSubscription {
    return eventEmitter.addListener('BoostAI:onMessageReceived', listener);
  }

  /**
   * Add listener for config received/updated events
   */
  addConfigListener(listener: (event: ConfigReceivedEvent) => void): EmitterSubscription {
    return eventEmitter.addListener('BoostAI:onConfigReceived', listener);
  }

  /**
   * Add listener for backend events (emitEvent JSON type)
   */
  addBackendEventListener(listener: (event: BackendEvent) => void): EmitterSubscription {
    return eventEmitter.addListener('BoostAI:onBackendEvent', listener);
  }

  /**
   * Add listener for error events
   */
  addErrorListener(listener: (event: ErrorEvent) => void): EmitterSubscription {
    return eventEmitter.addListener('BoostAI:onError', listener);
  }

  /**
   * Add listener for UI events
   */
  addUIEventListener(listener: (event: UIEvent) => void): EmitterSubscription {
    return eventEmitter.addListener('BoostAI:onUIEvent', listener);
  }

  // ==================== Initialization & Configuration ====================

  /**
   * Initialize the SDK with domain
   * @param domain - Your Boost.ai domain (e.g., "your-name.boost.ai")
   * @returns Promise resolving to initial config
   */
  initialize(domain: string): Promise<ChatConfig> {
    return BoostAIModuleNative.initialize(domain);
  }

  /**
   * Set custom configuration (overrides server config)
   * @param config - Custom chat configuration
   */
  setCustomConfig(config: ChatConfig): Promise<void> {
    return BoostAIModuleNative.setCustomConfig(config);
  }

  /**
   * Get current configuration
   * @returns Promise resolving to current config
   */
  getConfig(): Promise<ChatConfig> {
    return BoostAIModuleNative.getConfig();
  }

  /**
   * Set language code
   * @param languageCode - BCP-47 language code (e.g., "en-US")
   */
  setLanguageCode(languageCode: string): void {
    if (isValidArg('setLanguageCode', languageCode, 'string')) {
      BoostAIModuleNative.setLanguageCode(languageCode);
    }
  }

  /**
   * Set user token for authenticated users
   * @param userToken - User token
   */
  setUserToken(userToken: string | null): void {
    if (isValidArg('setUserToken', userToken, 'string?')) {
      BoostAIModuleNative.setUserToken(userToken ?? null);
    }
  }

  /**
   * Set conversation ID to resume
   * @param conversationId - Conversation ID
   */
  setConversationId(conversationId: string | null): void {
    if (isValidArg('setConversationId', conversationId, 'string?')) {
      BoostAIModuleNative.setConversationId(conversationId ?? null);
    }
  }

  /**
   * Get current conversation ID
   * @returns Promise resolving to conversation ID
   */
  getConversationId(): Promise<string | null> {
    return BoostAIModuleNative.getConversationId();
  }

  /**
   * Enable/disable certificate pinning
   * @param enabled - Whether to enable certificate pinning
   */
  setCertificatePinningEnabled(enabled: boolean): void {
    if (isValidArg('setCertificatePinningEnabled', enabled, 'boolean')) {
      BoostAIModuleNative.setCertificatePinningEnabled(enabled);
    }
  }

  /**
   * Register a font under `name` for use in `chatPanel.styling.fonts` (e.g. `bodyFont: name`).
   *
   * - `{ android, ios }`: Android `res/font` resource name (or ID), iOS PostScript name of a bundled font.
   * - a string: the same font name on both platforms (Android resource name / iOS PostScript name).
   * - a number: Android `R.font.*` resource ID (Android only; ignored on iOS).
   *
   * On iOS, a font name in `styling.fonts` that isn't registered is used directly as a PostScript name.
   * @example BoostAI.registerFont('brand', { android: 'inter_regular', ios: 'Inter-Regular' });
   */
  registerFont(name: string, font: FontSource | string | number): void {
    if (typeof font === 'number') {
      BoostAIModuleNative.registerFont(name, font);
      return;
    }
    const source: FontSource = typeof font === 'string' ? { android: font, ios: font } : font;
    const platformFont = Platform.OS === 'ios' ? source.ios : source.android;
    if (platformFont === undefined) {
      return;
    }
    if (typeof platformFont === 'number') {
      BoostAIModuleNative.registerFont(name, platformFont);
    } else {
      BoostAIModuleNative.registerFontName(name, platformFont);
    }
  }

  // ==================== Backend properties ====================

  /**
   * Set a free-form custom payload forwarded to external APIs on each request
   * @param payload - Arbitrary JSON object, or null to clear
   */
  setCustomPayload(payload: Record<string, unknown> | null): void {
    if (isValidArg('setCustomPayload', payload, 'object?')) {
      BoostAIModuleNative.setCustomPayload(payload ?? null);
    }
  }

  /**
   * Set the user-group filter values. These take precedence over
   * `chatPanel.header.filters.filterValues` in the (custom) config, so use this when the
   * filter must change at runtime (e.g. switching market).
   * @param values - Array of filter value strings, or `null` to clear (config values apply again)
   */
  setFilterValues(values: string[] | null): void {
    if (isValidArg('setFilterValues', values, 'stringArray?')) {
      BoostAIModuleNative.setFilterValues(values ?? null);
    }
  }

  /** Set the conversation reference string */
  setReference(reference: string): void {
    if (isValidArg('setReference', reference, 'string')) {
      BoostAIModuleNative.setReference(reference);
    }
  }

  /** Set the VAN id */
  setVanId(vanId: number): void {
    if (isValidArg('setVanId', vanId, 'number')) {
      BoostAIModuleNative.setVanId(vanId);
    }
  }

  /** Set the human-chat skill */
  setSkill(skill: string | null): void {
    if (isValidArg('setSkill', skill, 'string?')) {
      BoostAIModuleNative.setSkill(skill ?? null);
    }
  }

  /** Set the human-chat poll interval in milliseconds */
  setPollInterval(intervalMs: number): void {
    if (isValidArg('setPollInterval', intervalMs, 'number')) {
      BoostAIModuleNative.setPollInterval(intervalMs);
    }
  }

  /** Request clean (plain-text) responses instead of HTML */
  setClean(clean: boolean): void {
    if (isValidArg('setClean', clean, 'boolean')) {
      BoostAIModuleNative.setClean(clean);
    }
  }

  /** Allow the conversation to be deleted (affects stop/delete behavior) */
  setAllowDeleteConversation(allow: boolean): void {
    if (isValidArg('setAllowDeleteConversation', allow, 'boolean')) {
      BoostAIModuleNative.setAllowDeleteConversation(allow);
    }
  }

  /** Allow the SDK to automatically reset local state on stop/delete */
  setAllowAutomaticResetConversationState(allow: boolean): void {
    if (isValidArg('setAllowAutomaticResetConversationState', allow, 'boolean')) {
      BoostAIModuleNative.setAllowAutomaticResetConversationState(allow);
    }
  }

  /** Set the maximum number of input characters */
  setMaxInputChars(maxChars: number): void {
    if (isValidArg('setMaxInputChars', maxChars, 'number')) {
      BoostAIModuleNative.setMaxInputChars(maxChars);
    }
  }

  /** Set the privacy policy URL */
  setPrivacyPolicyUrl(url: string): void {
    if (isValidArg('setPrivacyPolicyUrl', url, 'string')) {
      BoostAIModuleNative.setPrivacyPolicyUrl(url);
    }
  }

  /** Set the Accept-Language header sent with requests */
  setAcceptLanguageHeader(header: string | null): void {
    if (isValidArg('setAcceptLanguageHeader', header, 'string?')) {
      BoostAIModuleNative.setAcceptLanguageHeader(header ?? null);
    }
  }

  // ==================== Secure Chat ====================

  /**
   * Send a secure-chat login event for an authenticated user
   * @param userToken - The authenticated user token
   * @returns Promise resolving to the API message
   */
  loginEvent(userToken: string): Promise<APIMessage> {
    return BoostAIModuleNative.loginEvent(userToken);
  }

  // ==================== Conversation Control ====================

  /**
   * Start a new conversation
   * @param options - Start options (optional)
   * @returns Promise resolving to API message
   */
  start(options?: StartOptions): Promise<APIMessage> {
    return BoostAIModuleNative.start(options || null);
  }

  /**
   * Stop/block the conversation
   * @returns Promise resolving to API message
   */
  stop(): Promise<APIMessage> {
    return BoostAIModuleNative.stop();
  }

  /**
   * Resume an existing conversation
   * @param options - Resume options (optional)
   * @returns Promise resolving to API message
   */
  resume(options?: ResumeOptions): Promise<APIMessage> {
    return BoostAIModuleNative.resume(options || null);
  }

  /**
   * Delete conversation data (see {@link setAllowDeleteConversation}).
   * @returns Promise resolving to API message
   */
  deleteConversation(): Promise<APIMessage> {
    return BoostAIModuleNative.deleteConversation();
  }

  /**
   * Alias of {@link deleteConversation}, kept for compatibility; same behaviour.
   * @returns Promise resolving to API message
   */
  delete(): Promise<APIMessage> {
    return BoostAIModuleNative.deleteConversation();
  }

  /**
   * Reset conversation (clears local state)
   */
  resetConversation(): void {
    BoostAIModuleNative.resetConversation();
  }

  // ==================== Messaging ====================

  /**
   * Send a text message
   * @param text - Message text
   * @returns Promise resolving to API message
   */
  sendMessage(text: string): Promise<APIMessage> {
    return BoostAIModuleNative.sendMessage(text);
  }

  /**
   * Trigger an action button
   * @param id - Action ID
   * @returns Promise resolving to API message
   */
  actionButton(id: string): Promise<APIMessage> {
    return BoostAIModuleNative.actionButton(id);
  }

  /**
   * Log URL button click
   * @param id - Button ID
   * @returns Promise resolving to null
   */
  urlButton(id: string): Promise<void> {
    return BoostAIModuleNative.urlButton(id);
  }

  /**
   * Trigger an action flow element
   * @param id - Action ID
   * @returns Promise resolving to API message
   */
  triggerAction(id: string): Promise<APIMessage> {
    return BoostAIModuleNative.triggerAction(id);
  }

  /**
   * Send a smart reply
   * @param value - Smart reply value
   * @returns Promise resolving to API message
   */
  sendSmartReply(value: string): Promise<APIMessage> {
    return BoostAIModuleNative.sendSmartReply(value);
  }

  /**
   * Send a human chat message
   * @param value - Message text
   * @returns Promise resolving to API message
   */
  sendHumanChatMessage(value: string): Promise<APIMessage> {
    return BoostAIModuleNative.sendHumanChatMessage(value);
  }

  /**
   * Send client typing indicator
   * @param value - Current input text
   * @returns Promise resolving to typing info (length, maxLength)
   */
  clientTyping(value: string): Promise<ClientTyping> {
    return BoostAIModuleNative.clientTyping(value) as Promise<ClientTyping>;
  }

  // ==================== Feedback ====================

  /**
   * Send message feedback (thumbs up/down)
   * @param id - Message ID
   * @param value - A `FeedbackValue`, or the numeric form
   *   (1=positive, -1=negative, 0=remove positive, -2=remove negative)
   * @returns Promise resolving to API message
   */
  sendFeedback(id: string, value: FeedbackValue | number): Promise<APIMessage> {
    const numeric =
      typeof value === 'number'
        ? value
        : Object.prototype.hasOwnProperty.call(FEEDBACK_VALUE_CODES, value)
          ? FEEDBACK_VALUE_CODES[value]
          : undefined;
    if (numeric === undefined || !VALID_FEEDBACK_CODES.has(numeric)) {
      // Same shape as the native rejection (`code: 'FEEDBACK_ERROR'`) so callers can handle both alike.
      const error = Object.assign(
        new Error(`Invalid feedback value: ${String(value)} (expected 1, -1, 0 or -2)`),
        { code: 'FEEDBACK_ERROR' }
      );
      return Promise.reject(error);
    }
    return BoostAIModuleNative.sendFeedback(id, numeric);
  }

  /**
   * Send conversation feedback. The rating is thumbs up/down: any value > 0 is sent as positive (1),
   * anything else as negative (0) — both native SDKs only support these two values.
   * @param rating - 1 (positive) or 0 (negative)
   * @param text - Feedback text (optional)
   * @returns Promise resolving to API message
   */
  sendConversationFeedback(rating: number, text?: string): Promise<APIMessage> {
    return BoostAIModuleNative.sendConversationFeedback(rating > 0 ? 1 : 0, text || null);
  }

  // ==================== Human Chat ====================

  /**
   * Poll for new messages (human chat)
   * @returns Promise resolving to API message
   */
  poll(): Promise<APIMessage> {
    return BoostAIModuleNative.poll();
  }

  /**
   * Stop polling for messages
   * @returns Promise resolving to API message
   */
  pollStop(): Promise<APIMessage> {
    return BoostAIModuleNative.pollStop();
  }

  /**
   * Start the human-chat poll loop (the native chat panels do this automatically; use it for a
   * headless/custom UI). New messages arrive through `addMessageListener`.
   */
  startPolling(): void {
    BoostAIModuleNative.startPolling();
  }

  /** Stop the human-chat poll loop. */
  stopPolling(): void {
    BoostAIModuleNative.stopPolling();
  }

  /**
   * Pause polling without forgetting that the conversation is in human chat, e.g. while your own
   * (headless) chat UI is hidden. Resume with `allowPolling()`. The native chat panels suspend and
   * resume polling themselves; don't drive this from `AppState` while a native panel is open (on
   * Android the chat screen is a separate activity, so `AppState` can report `background` while the
   * chat is visible).
   */
  suspendPolling(): void {
    BoostAIModuleNative.suspendPolling();
  }

  /** Resume polling after `suspendPolling()`; restarts the poll loop if the conversation is in human chat. */
  allowPolling(): void {
    BoostAIModuleNative.allowPolling();
  }

  // ==================== Custom message rendering ====================

  /**
   * Render matching message elements in the native chat panels (modal, `BoostAIChatView`, avatar)
   * with your own React Native component. Elements that don't match keep the default rendering.
   * The component receives `ElementRendererProps` and is sized to the message width and its own
   * content height. It can call `BoostAI.*` (e.g. `actionButton`, `sendMessage`) for interaction.
   *
   * @example
   * BoostAI.setElementRenderer('OrderCard', OrderCard, { jsonTypes: ['order'] });
   * @param componentName - Name to register the component under (`AppRegistry.registerComponent`)
   * @param component - The component, or `null` to only point at an already registered name
   * @param options - Which elements to render (default: all `json` elements)
   */
  setElementRenderer(
    componentName: string,
    component: ComponentType<ElementRendererProps> | null,
    options: Omit<ElementRendererConfig, 'componentName'> = {}
  ): void {
    if (component) {
      AppRegistry.registerComponent(componentName, () => component);
    }
    const config: ElementRendererConfig = { componentName, ...options };
    BoostAIModuleNative.setElementRenderer(config);
  }

  /** Stop custom rendering; new messages use the SDK's default rendering again. */
  clearElementRenderer(): void {
    BoostAIModuleNative.setElementRenderer(null);
  }

  /** Whether the conversation is currently queued for or assigned to a human agent. */
  isInHumanChat(): Promise<boolean> {
    return BoostAIModuleNative.isInHumanChat();
  }

  // ==================== File Upload ====================

  /**
   * Upload files to the configured file-upload service (`settings.fileUploadServiceEndpointUrl`) and post
   * them to the conversation.
   * @param files - Local files: `{ uri, name?, type? }` (`file://` URIs; also `content://` on Android)
   * @param message - Optional message text
   * @returns Promise resolving to API message
   */
  sendFiles(files: FileToSend[], message?: string): Promise<APIMessage> {
    return BoostAIModuleNative.sendFiles(files, message || null);
  }

  // ==================== Download ====================

  /**
   * Download conversation as text
   * @param userToken - Optional user token
   * @returns Promise resolving to API message with download content
   */
  downloadConversation(userToken?: string): Promise<APIMessage> {
    return BoostAIModuleNative.downloadConversation(userToken || null);
  }

  // ==================== State Management ====================

  /**
   * Get all messages in the current conversation
   * @returns Promise resolving to array of API messages
   */
  getMessages(): Promise<APIMessage[]> {
    return BoostAIModuleNative.getMessages();
  }

  // ==================== UI ====================

  /**
   * Open the native chat panel (Android: full-screen chat activity; iOS: full-screen modal, or a page sheet
   * with `isDialog: false`).
   * @param customConfig - Optional config for this panel (defaults to the one from `setCustomConfig`)
   * @param options - `isDialog` (close/minimize buttons, default true), `startConversationOnLoad` (default true)
   */
  openChatModal(customConfig?: ChatConfig, options?: ChatModalOptions): void {
    BoostAIModuleNative.openChatModal(customConfig || null, options || null);
  }

  /**
   * Start the conversation in an open chat panel that was opened with `startConversationOnLoad: false`
   * (e.g. once the user's token is available after an async login). No-op when no panel is waiting.
   */
  startPanelConversation(options?: PanelStartOptions): void {
    BoostAIModuleNative.startPanelConversation(options || null);
  }

  /**
   * Configure how links tapped in the native chat panels are opened. Pass `null` to restore the SDK
   * default (in-app browser, nothing intercepted).
   */
  setUrlHandling(config: UrlHandlingConfig | null): void {
    if (isValidArg('setUrlHandling', config, 'object?')) {
      BoostAIModuleNative.setUrlHandling(config ?? null);
    }
  }

  /**
   * Add listener for links intercepted by `setUrlHandling({ interceptPatterns })`
   */
  addUrlInterceptedListener(listener: (event: UrlInterceptedEvent) => void): EmitterSubscription {
    return eventEmitter.addListener('BoostAI:onUrlIntercepted', listener);
  }
}

export const BoostAI = new BoostAIModuleClass();
export default BoostAI;
