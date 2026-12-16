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
