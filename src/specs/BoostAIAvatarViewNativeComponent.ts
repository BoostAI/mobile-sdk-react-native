/**
 * Fabric component specification for BoostAIAvatarView
 * This file is used by CodeGen to generate native bindings
 */

import {codegenNativeComponent} from 'react-native';
import type {CodegenTypes, HostComponent, ViewProps} from 'react-native';

export interface NativeProps extends ViewProps {
  /** Android drawable resource name for the avatar image */
  avatarImageResource?: string;
  /** Start the conversation when the chat opens from the avatar; false → wait for `startPanelConversation` */
  startConversationOnLoad?: CodegenTypes.WithDefault<boolean, true>;
  // Custom styling is taken from the global config (BoostAI.setCustomConfig) — Fabric view props
  // cannot carry an arbitrary config object.
}

export default codegenNativeComponent<NativeProps>('BoostAIAvatarView') as HostComponent<NativeProps>;
