/**
 * Fabric component specification for BoostAIAvatarView
 * This file is used by CodeGen to generate native bindings
 */

import type {ViewProps} from 'react-native';
import type {HostComponent} from 'react-native';
// The top-level `codegenNativeComponent` export only exists from RN 0.80; the peer range starts at 0.76.
// eslint-disable-next-line @react-native/no-deep-imports
import codegenNativeComponent from 'react-native/Libraries/Utilities/codegenNativeComponent';
import type {WithDefault} from 'react-native/Libraries/Types/CodegenTypes';

export interface NativeProps extends ViewProps {
  /** Android drawable resource name for the avatar image */
  avatarImageResource?: string;
  /** Start the conversation when the chat opens from the avatar; false → wait for `startPanelConversation` */
  startConversationOnLoad?: WithDefault<boolean, true>;
  // Custom styling is taken from the global config (BoostAI.setCustomConfig) — Fabric view props
  // cannot carry an arbitrary config object.
}

export default codegenNativeComponent<NativeProps>('BoostAIAvatarView') as HostComponent<NativeProps>;
