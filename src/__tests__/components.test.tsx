/**
 * Components — BoostAIChatView, BoostAIAvatarView, BoostAIModalTouchable.
 * Asserts the host (native) component name and props, and that imperative ref methods dispatch the
 * view commands the native view managers implement ('close', 'showSettings', ...).
 */
import React, { createRef } from 'react';
import { Text, UIManager } from 'react-native';
import { fireEvent, render, screen } from '@testing-library/react-native';
import { BoostAIChatView, BoostAIChatViewRef } from '../BoostAIChatView';
import { BoostAIAvatarView } from '../BoostAIAvatarView';
import { BoostAIModalTouchable } from '../BoostAIModalTouchable';
import type { ChatConfig } from '../types';
import { nativeBoostAI } from './__support__/nativeBoostAIMock';

/** Host elements rendered by mockNativeComponent carry the native view name as their type. */
const hostOf = (name: string) =>
  screen.UNSAFE_root.findAll((node: { type: unknown }) => node.type === name)[0];

describe('BoostAIChatView', () => {
  it('renders the BoostAIChatView native component with isDialog and style', () => {
    render(<BoostAIChatView isDialog style={{ flex: 1 }} />);
    const host = hostOf('BoostAIChatView');
    expect(host).toBeDefined();
    expect(host.props.isDialog).toBe(true);
    expect(host.props.style).toEqual({ flex: 1 });
  });

  it('isDialog is undefined (native default) when not given', () => {
    render(<BoostAIChatView />);
    expect(hostOf('BoostAIChatView').props.isDialog).toBeUndefined();
  });

  const commands: Array<keyof BoostAIChatViewRef> = [
    'close',
    'showSettings',
    'hideSettings',
    'showFeedback',
    'hideFeedback',
  ];

  it.each(commands)('ref.%s() dispatches the "%s" view command with no args', (command) => {
    const ref = createRef<BoostAIChatViewRef>();
    render(<BoostAIChatView ref={ref} />);
    ref.current![command]();
    const dispatch = UIManager.dispatchViewManagerCommand as jest.Mock;
    expect(dispatch).toHaveBeenCalledTimes(1);
    const [tag, name, args] = dispatch.mock.calls[0];
    expect(typeof tag).toBe('number');
    expect(name).toBe(command);
    expect(args).toEqual([]);
  });

  it('does not dispatch commands after unmount', () => {
    const ref = createRef<BoostAIChatViewRef>();
    const { unmount } = render(<BoostAIChatView ref={ref} />);
    const handle = ref.current!;
    unmount();
    handle.close();
    expect(UIManager.dispatchViewManagerCommand).not.toHaveBeenCalled();
  });
});

describe('BoostAIAvatarView', () => {
  it('renders the BoostAIAvatarView native component with avatarImageResource', () => {
    render(<BoostAIAvatarView avatarImageResource="my_avatar" style={{ width: 64, height: 64 }} />);
    const host = hostOf('BoostAIAvatarView');
    expect(host).toBeDefined();
    expect(host.props.avatarImageResource).toBe('my_avatar');
    expect(host.props.style).toEqual({ width: 64, height: 64 });
  });
});

describe('BoostAIModalTouchable', () => {
  it('renders its children', () => {
    render(
      <BoostAIModalTouchable>
        <Text>Chat with us</Text>
      </BoostAIModalTouchable>
    );
    expect(screen.getByText('Chat with us')).toBeTruthy();
  });

  it('calls onPress first, then openChatModal(customConfig)', () => {
    const customConfig: ChatConfig = { chatPanel: { header: { title: 'Help' } } };
    const onPress = jest.fn();
    render(
      <BoostAIModalTouchable customConfig={customConfig} onPress={onPress}>
        <Text>open</Text>
      </BoostAIModalTouchable>
    );
    fireEvent.press(screen.getByText('open'));
    expect(onPress).toHaveBeenCalledTimes(1);
    expect(nativeBoostAI.openChatModal).toHaveBeenCalledWith(customConfig, null);
    expect(onPress.mock.invocationCallOrder[0]).toBeLessThan(
      nativeBoostAI.openChatModal.mock.invocationCallOrder[0]
    );
  });

  it('opens the modal with null config when none is given', () => {
    render(
      <BoostAIModalTouchable>
        <Text>open</Text>
      </BoostAIModalTouchable>
    );
    fireEvent.press(screen.getByText('open'));
    expect(nativeBoostAI.openChatModal).toHaveBeenCalledWith(null, null);
  });
});
