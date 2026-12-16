/**
 * Fabric component specification for BoostAIChatView
 * This file is used by CodeGen to generate native bindings
 */

import type {ViewProps} from 'react-native';
import type {HostComponent} from 'react-native';
import codegenNativeComponent from 'react-native/Libraries/Utilities/codegenNativeComponent';
import type {WithDefault} from 'react-native/Libraries/Types/CodegenTypes';

export interface NativeProps extends ViewProps {
  /** Show close and minimize buttons in the header (minimize hidden by `hideMinimizeButton`) */
  isDialog?: boolean;
  /** Show the chat header (title, filter picker, menu); default true */
  showHeader?: WithDefault<boolean, true>;
  /** Start (or resume) the conversation when the view appears; false → wait for `startPanelConversation` */
  startConversationOnLoad?: WithDefault<boolean, true>;
}

export default codegenNativeComponent<NativeProps>('BoostAIChatView') as HostComponent<NativeProps>;
