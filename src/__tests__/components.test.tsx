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

// Refs rendered by Test Renderer (RNTL 14) are not React Native host instances, so React Native's
// findNodeHandle cannot resolve them to a view tag. Give every mounted host instance its own tag.
jest.mock('react-native/Libraries/ReactNative/RendererProxy', () => {
  const tags = new WeakMap<object, number>();
  let lastTag = 0;
  return {
    ...jest.requireActual('react-native/Libraries/ReactNative/RendererProxy'),
    findNodeHandle: (instance: object | null) => {
      if (instance == null) {
        return null;
      }
      if (!tags.has(instance)) {
        tags.set(instance, ++lastTag);
      }
      return tags.get(instance);
    },
  };
});

/** Host elements rendered by mockNativeComponent carry the native view name as their type. */
const hostOf = (name: string) => screen.container.queryAll((node) => node.type === name)[0];

describe('BoostAIChatView', () => {
  it('renders the BoostAIChatView native component with isDialog and style', async () => {
    await render(<BoostAIChatView isDialog style={{ flex: 1 }} />);
    const host = hostOf('BoostAIChatView');
    expect(host).toBeDefined();
    expect(host.props.isDialog).toBe(true);
    expect(host.props.style).toEqual({ flex: 1 });
  });

  it('isDialog is undefined (native default) when not given', async () => {
    await render(<BoostAIChatView />);
    expect(hostOf('BoostAIChatView').props.isDialog).toBeUndefined();
  });

  const commands: Array<keyof BoostAIChatViewRef> = [
    'close',
    'showSettings',
    'hideSettings',
    'showFeedback',
    'hideFeedback',
  ];

  it.each(commands)('ref.%s() dispatches the "%s" view command with no args', async (command) => {
    const ref = createRef<BoostAIChatViewRef>();
    await render(<BoostAIChatView ref={ref} />);
    ref.current![command]();
    const dispatch = UIManager.dispatchViewManagerCommand as jest.Mock;
    expect(dispatch).toHaveBeenCalledTimes(1);
    const [tag, name, args] = dispatch.mock.calls[0];
    expect(Number.isInteger(tag)).toBe(true);
    expect(name).toBe(command);
    expect(args).toEqual([]);
  });

  it('does not dispatch commands after unmount', async () => {
    const ref = createRef<BoostAIChatViewRef>();
    const { unmount } = await render(<BoostAIChatView ref={ref} />);
    const handle = ref.current!;
    await unmount();
    handle.close();
    expect(UIManager.dispatchViewManagerCommand).not.toHaveBeenCalled();
  });
});

describe('BoostAIAvatarView', () => {
  it('renders the BoostAIAvatarView native component with avatarImageResource', async () => {
    await render(<BoostAIAvatarView avatarImageResource="my_avatar" style={{ width: 64, height: 64 }} />);
    const host = hostOf('BoostAIAvatarView');
    expect(host).toBeDefined();
    expect(host.props.avatarImageResource).toBe('my_avatar');
    expect(host.props.style).toEqual({ width: 64, height: 64 });
  });
});

describe('BoostAIModalTouchable', () => {
  it('renders its children', async () => {
    await render(
      <BoostAIModalTouchable>
        <Text>Chat with us</Text>
      </BoostAIModalTouchable>
    );
    expect(screen.getByText('Chat with us')).toBeTruthy();
  });

  it('calls onPress first, then openChatModal(customConfig)', async () => {
    const customConfig: ChatConfig = { chatPanel: { header: { title: 'Help' } } };
    const onPress = jest.fn();
    await render(
      <BoostAIModalTouchable customConfig={customConfig} onPress={onPress}>
        <Text>open</Text>
      </BoostAIModalTouchable>
    );
    await fireEvent.press(screen.getByText('open'));
    expect(onPress).toHaveBeenCalledTimes(1);
    expect(nativeBoostAI.openChatModal).toHaveBeenCalledWith(customConfig, null);
    expect(onPress.mock.invocationCallOrder[0]).toBeLessThan(
      nativeBoostAI.openChatModal.mock.invocationCallOrder[0]
    );
  });

  it('opens the modal with null config when none is given', async () => {
    await render(
      <BoostAIModalTouchable>
        <Text>open</Text>
      </BoostAIModalTouchable>
    );
    await fireEvent.press(screen.getByText('open'));
    expect(nativeBoostAI.openChatModal).toHaveBeenCalledWith(null, null);
  });
});
