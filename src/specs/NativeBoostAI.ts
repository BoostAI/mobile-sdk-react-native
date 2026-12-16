/**
 * TurboModule specification for Boost.ai SDK
 * This file is used by CodeGen to generate native bindings
 */

import type {TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';
import type {UnsafeObject} from 'react-native/Libraries/Types/CodegenTypes';

export interface Spec extends TurboModule {
  // ==================== Initialization & Configuration ====================

  initialize(domain: string): Promise<UnsafeObject>;
  setCustomConfig(config: UnsafeObject): Promise<void>;
  getConfig(): Promise<UnsafeObject>;
  setLanguageCode(languageCode: string): void;
  setUserToken(userToken: string | null): void;
  setConversationId(conversationId: string | null): void;
  getConversationId(): Promise<string | null>;
  setCertificatePinningEnabled(enabled: boolean): void;
  registerFont(name: string, resourceId: number): void;
  registerFontName(name: string, fontName: string): void;
  setElementRenderer(config: UnsafeObject | null): void;

  // ==================== Backend properties ====================

  setCustomPayload(payload: UnsafeObject | null): void;
  setFilterValues(values: string[] | null): void;
  setReference(reference: string): void;
  setVanId(vanId: number): void;
  setSkill(skill: string | null): void;
  setPollInterval(intervalMs: number): void;
  setClean(clean: boolean): void;
  setAllowDeleteConversation(allow: boolean): void;
  setAllowAutomaticResetConversationState(allow: boolean): void;
  setMaxInputChars(maxChars: number): void;
  setPrivacyPolicyUrl(url: string): void;
  setAcceptLanguageHeader(header: string | null): void;

  // ==================== Secure chat ====================

  loginEvent(userToken: string): Promise<UnsafeObject>;

  // ==================== Conversation Control ====================

  start(options: UnsafeObject | null): Promise<UnsafeObject>;
  stop(): Promise<UnsafeObject>;
  resume(options: UnsafeObject | null): Promise<UnsafeObject>;
  delete(): Promise<UnsafeObject>;
  resetConversation(): void;

  // ==================== Messaging ====================

  sendMessage(text: string): Promise<UnsafeObject>;
  actionButton(id: string): Promise<UnsafeObject>;
  urlButton(id: string): Promise<void>;
  triggerAction(id: string): Promise<UnsafeObject>;
  sendSmartReply(value: string): Promise<UnsafeObject>;
  sendHumanChatMessage(value: string): Promise<UnsafeObject>;
  clientTyping(value: string): Promise<UnsafeObject>;

  // ==================== Feedback ====================

  sendFeedback(id: string, value: number): Promise<UnsafeObject>;
  sendConversationFeedback(rating: number, text: string | null): Promise<UnsafeObject>;

  // ==================== Human Chat ====================

  poll(): Promise<UnsafeObject>;
  pollStop(): Promise<UnsafeObject>;
  startPolling(): void;
  stopPolling(): void;
  suspendPolling(): void;
  allowPolling(): void;
  isInHumanChat(): Promise<boolean>;

  // ==================== File Upload ====================

  sendFiles(files: UnsafeObject[], message: string | null): Promise<UnsafeObject>;

  // ==================== Download ====================

  downloadConversation(userToken: string | null): Promise<UnsafeObject>;

  // ==================== State Management ====================

  getMessages(): Promise<UnsafeObject[]>;

  // ==================== UI ====================

  openChatModal(customConfig: UnsafeObject | null, options: UnsafeObject | null): void;
  startPanelConversation(options: UnsafeObject | null): void;
  setUrlHandling(config: UnsafeObject | null): void;

  // ==================== Event emitter (required by NativeEventEmitter) ====================

  addListener(eventName: string): void;
  removeListeners(count: number): void;
}

export default TurboModuleRegistry.getEnforcing<Spec>('BoostAI');
