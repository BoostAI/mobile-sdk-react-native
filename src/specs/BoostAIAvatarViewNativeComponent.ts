/**
 * Fabric component specification for BoostAIAvatarView
 * This file is used by CodeGen to generate native bindings
 */

import type {ViewProps} from 'react-native';
import type {HostComponent} from 'react-native';
import codegenNativeComponent from 'react-native/Libraries/Utilities/codegenNativeComponent';

export interface NativeProps extends ViewProps {
  /** Android drawable resource name for the avatar image */
  avatarImageResource?: string;
  // Custom styling is taken from the global config (BoostAI.setCustomConfig) — Fabric view props
  // cannot carry an arbitrary config object.
}

export default codegenNativeComponent<NativeProps>('BoostAIAvatarView') as HostComponent<NativeProps>;
