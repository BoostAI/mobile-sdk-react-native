/**
 * TurboModule specification for Boost.ai SDK
 * This file is used by CodeGen to generate native bindings
 */

import type {CodegenTypes, TurboModule} from 'react-native';
import {TurboModuleRegistry} from 'react-native';

export interface Spec extends TurboModule {
  // ==================== Initialization & Configuration ====================

  initialize(domain: string): Promise<CodegenTypes.UnsafeObject>;
  setCustomConfig(config: CodegenTypes.UnsafeObject): Promise<void>;
  getConfig(): Promise<CodegenTypes.UnsafeObject>;
  setLanguageCode(languageCode: string): void;
  setUserToken(userToken: string | null): void;
  setConversationId(conversationId: string | null): void;
  getConversationId(): Promise<string | null>;
  setCertificatePinningEnabled(enabled: boolean): void;
  registerFont(name: string, resourceId: number): void;
  registerFontName(name: string, fontName: string): void;
  setElementRenderer(config: CodegenTypes.UnsafeObject | null): void;

  // ==================== Backend properties ====================

  setCustomPayload(payload: CodegenTypes.UnsafeObject | null): void;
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

  loginEvent(userToken: string): Promise<CodegenTypes.UnsafeObject>;

  // ==================== Conversation Control ====================

  start(options: CodegenTypes.UnsafeObject | null): Promise<CodegenTypes.UnsafeObject>;
  stop(): Promise<CodegenTypes.UnsafeObject>;
  resume(options: CodegenTypes.UnsafeObject | null): Promise<CodegenTypes.UnsafeObject>;
  // Not `delete`: React Native codegen before 0.83 emits spec methods as C++ methods of the same name,
  // and `delete` is a C++ keyword. The public JS API keeps `BoostAI.delete()` as an alias.
  deleteConversation(): Promise<CodegenTypes.UnsafeObject>;
  resetConversation(): void;

  // ==================== Messaging ====================

  sendMessage(text: string): Promise<CodegenTypes.UnsafeObject>;
  actionButton(id: string): Promise<CodegenTypes.UnsafeObject>;
  urlButton(id: string): Promise<void>;
  triggerAction(id: string): Promise<CodegenTypes.UnsafeObject>;
  sendSmartReply(value: string): Promise<CodegenTypes.UnsafeObject>;
  sendHumanChatMessage(value: string): Promise<CodegenTypes.UnsafeObject>;
  clientTyping(value: string): Promise<CodegenTypes.UnsafeObject>;

  // ==================== Feedback ====================

  sendFeedback(id: string, value: number): Promise<CodegenTypes.UnsafeObject>;
  sendConversationFeedback(rating: number, text: string | null): Promise<CodegenTypes.UnsafeObject>;

  // ==================== Human Chat ====================

  poll(): Promise<CodegenTypes.UnsafeObject>;
  pollStop(): Promise<CodegenTypes.UnsafeObject>;
  startPolling(): void;
  stopPolling(): void;
  suspendPolling(): void;
  allowPolling(): void;
  isInHumanChat(): Promise<boolean>;

  // ==================== File Upload ====================

  sendFiles(files: CodegenTypes.UnsafeObject[], message: string | null): Promise<CodegenTypes.UnsafeObject>;

  // ==================== Download ====================

  downloadConversation(userToken: string | null): Promise<CodegenTypes.UnsafeObject>;

  // ==================== State Management ====================

  getMessages(): Promise<CodegenTypes.UnsafeObject[]>;

  // ==================== UI ====================

  openChatModal(customConfig: CodegenTypes.UnsafeObject | null, options: CodegenTypes.UnsafeObject | null): void;
  startPanelConversation(options: CodegenTypes.UnsafeObject | null): void;
  setUrlHandling(config: CodegenTypes.UnsafeObject | null): void;

  // ==================== Event emitter (required by NativeEventEmitter) ====================

  addListener(eventName: string): void;
  removeListeners(count: number): void;
}

export default TurboModuleRegistry.getEnforcing<Spec>('BoostAI');
