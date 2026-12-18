/**
 * BoostAIChatView Component
 * Fabric native chat UI component
 */

import React, { useRef, useCallback, useImperativeHandle, forwardRef } from 'react';
import {
  UIManager,
  findNodeHandle,
  StyleProp,
  ViewStyle,
} from 'react-native';
import type { ChatConfig } from './types';
import BoostAIChatViewNativeComponent from './specs/BoostAIChatViewNativeComponent';

const BoostAIChatViewNative = BoostAIChatViewNativeComponent as any;

export interface BoostAIChatViewProps {
  /**
   * @deprecated Has no effect: Fabric cannot carry arbitrary objects as view props, so this
   * value never reaches native. Use `BoostAI.setCustomConfig()` before mounting the view.
   */
  customConfig?: ChatConfig;
  /** Show close and minimize buttons in the header (minimize hidden by `hideMinimizeButton`) */
  isDialog?: boolean;
  /** Show the chat header with title, filter picker and menu (default true) */
  showHeader?: boolean;
  /**
   * Start (or resume) the conversation when the view appears (default true). Set to false to open the
   * chat first and call `BoostAI.startPanelConversation({ userToken })` once the user is logged in.
   */
  startConversationOnLoad?: boolean;
  /** Style */
  style?: StyleProp<ViewStyle>;
}

export interface BoostAIChatViewRef {
  /** Close the chat */
  close: () => void;
  /** Show settings menu */
  showSettings: () => void;
  /** Hide settings menu */
  hideSettings: () => void;
  /** Show feedback dialog */
  showFeedback: () => void;
  /** Hide feedback dialog */
  hideFeedback: () => void;
}

/**
 * BoostAIChatView - Native chat UI component
 *
 * @example
 * ```tsx
 * const chatRef = useRef<BoostAIChatViewRef>(null);
 *
 * <BoostAIChatView
 *   ref={chatRef}
 *   isDialog={false}
 *   style={styles.chat}
 * />
 *
 * // Call methods
 * chatRef.current?.close();
 * ```
 */
export const BoostAIChatView = forwardRef<BoostAIChatViewRef, BoostAIChatViewProps>(
  (props, ref) => {
    const nativeRef = useRef(null);

    const dispatchCommand = useCallback((commandName: string, args: any[] = []) => {
      const handle = findNodeHandle(nativeRef.current);
      if (handle != null) {
        // RN's strict TypeScript API types the command as a number (a Paper command id). The view
        // managers export their commands by name, which UIManager forwards to Fabric unchanged.
        UIManager.dispatchViewManagerCommand(handle, commandName as unknown as number, args);
      }
    }, []);

    useImperativeHandle(ref, () => ({
      close: () => dispatchCommand('close'),
      showSettings: () => dispatchCommand('showSettings'),
      hideSettings: () => dispatchCommand('hideSettings'),
      showFeedback: () => dispatchCommand('showFeedback'),
      hideFeedback: () => dispatchCommand('hideFeedback'),
    }));

    return <BoostAIChatViewNative ref={nativeRef} {...props} />;
  }
);

BoostAIChatView.displayName = 'BoostAIChatView';

export default BoostAIChatView;
