import type { Element, ElementType } from './Messages';

/**
 * Options for conversation start/resume commands.
 * Mirrors the Kotlin SDK CommandStart / CommandResume parameters.
 */

export interface StartOptions {
  /** Identifies an authenticated user */
  userToken?: string;
  /** BCP-47 language code, e.g. "en-US" */
  language?: string;
  /** Intent id to set the conversation in a specific context */
  contextIntentId?: number;
  /** Specific action id to trigger instead of the configured welcome message */
  triggerAction?: number;
  /** Specific action id to trigger for authenticated users */
  authTriggerAction?: number;
  /** Human-chat skill for the conversation */
  skill?: string;
  /** Request clean (plain-text) responses */
  clean?: boolean;
  /** Free-form payload forwarded to external APIs */
  customPayload?: Record<string, unknown>;
  /** Preferred client languages, in BCP-47 format */
  preferredClientLanguages?: string[];
  /** Skip displaying the welcome message */
  skipWelcomeMessage?: boolean;
  /** User-group filter values (applied to the backend before START) */
  filterValues?: string[];
}

/** A local file for `BoostAI.sendFiles`. */
export interface FileToSend {
  /** `file://` URI (iOS and Android) or `content://` URI (Android) */
  uri: string;
  /** File name sent to the upload service; derived from the URI when omitted */
  name?: string;
  /** MIME type; derived from the file extension when omitted */
  type?: string;
}

export interface ResumeOptions {
  /** Conversation id to resume */
  conversationId?: string;
  /** Identifies an authenticated user */
  userToken?: string;
  /** Free-form payload forwarded to external APIs */
  customPayload?: Record<string, unknown>;
  /** Human-chat skill for the conversation */
  skill?: string;
  /** BCP-47 language code */
  language?: string;
  /** Skip displaying the welcome message */
  skipWelcomeMessage?: boolean;
}

/** Platform font references for `BoostAI.registerFont`. */
export interface FontSource {
  /** Android: `res/font` resource name (e.g. `'inter_regular'` for `R.font.inter_regular`) or resource ID */
  android?: string | number;
  /** iOS: PostScript name of a font bundled with the app (e.g. `'Inter-Regular'`) */
  ios?: string;
}

/**
 * Which message elements a custom React Native component renders inside the native chat.
 * Elements that don't match keep the SDK's default rendering.
 */
export interface ElementRendererConfig {
  /** Name the component was registered under with `AppRegistry.registerComponent` */
  componentName: string;
  /** Element types to render (default `['json']`) */
  elementTypes?: ElementType[];
  /** For `json` elements: only those whose `payload.json.type` is one of these (default: all) */
  jsonTypes?: string[];
}

/** Props the custom element component receives. */
export interface ElementRendererProps {
  /** The element, in the same shape as in `APIMessage` */
  element: Element;
  /** Id of the response the element belongs to (Android only; `null` on iOS) */
  responseId: string | null;
  /** `true` for the user's own messages (Android only; `null` on iOS) */
  isClient: boolean | null;
}

/** Options for `BoostAI.openChatModal`. */
export interface ChatModalOptions {
  /** Show close and minimize buttons (default true; minimize hidden by `hideMinimizeButton`) */
  isDialog?: boolean;
  /** Start (or resume) the conversation when the panel opens (default true); false → wait for `startPanelConversation` */
  startConversationOnLoad?: boolean;
}

/** Options for `BoostAI.startPanelConversation` (async login: open the chat first, start once the token is known). */
export interface PanelStartOptions {
  /** Authenticated user token to start with */
  userToken?: string;
  /** Custom payload sent with the start command */
  customPayload?: Record<string, unknown>;
}

/** How links tapped in the native chat panels are opened. */
export interface UrlHandlingConfig {
  /** Open external links in the system browser instead of an in-app browser (default false) */
  openInSystemBrowser?: boolean;
  /**
   * Regular expressions (JavaScript-compatible source strings) matched against the full URL. A matching
   * link is NOT opened by the SDK; `BoostAI:onUrlIntercepted` fires instead so the app can handle it
   * (e.g. deep links into the app).
   */
  interceptPatterns?: string[];
}
