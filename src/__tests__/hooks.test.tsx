/**
 * src/hooks — useBoostAI, useBoostAIMessages, useBoostAIEvents, useBoostAIAllEvents.
 * Runs against the mocked TurboModule; events are injected through RCTDeviceEventEmitter exactly as
 * the native modules deliver them.
 */
import { act, renderHook, waitFor } from '@testing-library/react-native';
import { DeviceEventEmitter } from 'react-native';
import { useBoostAI } from '../hooks/useBoostAI';
import { useBoostAIMessages } from '../hooks/useBoostAIMessages';
import { useBoostAIAllEvents, useBoostAIEvents } from '../hooks/useBoostAIEvents';
import type { APIMessage, BoostAIEvent, ChatConfig } from '../types';
import { fixtureConfig, fixtureMessage, nativeBoostAI } from './__support__/nativeBoostAIMock';

const emitUIEvent = (event: BoostAIEvent, detail?: unknown) =>
  act(() => {
    DeviceEventEmitter.emit('BoostAI:onUIEvent', { event, detail });
  });

const emitMessage = (message: APIMessage) =>
  act(() => {
    DeviceEventEmitter.emit('BoostAI:onMessageReceived', { message });
  });

/** Lets pending promise callbacks (and resulting state updates) run. */
const flush = () => act(async () => {});

describe('useBoostAI', () => {
  it('sets the language before and the user token after initialize, then exposes the server config', async () => {
    // Keep initialize pending: the (async) render flushes promises that are already settled
    let resolveInitialize: (config: ChatConfig) => void = () => {};
    nativeBoostAI.initialize.mockImplementationOnce(
      () => new Promise<ChatConfig>((resolve) => (resolveInitialize = resolve))
    );
    const { result } = await renderHook(() =>
      useBoostAI({ domain: 'sdk.boost.ai', languageCode: 'nb-NO', userToken: 'tok' })
    );
    expect(result.current.isInitialized).toBe(false);

    await act(async () => resolveInitialize(fixtureConfig));
    await waitFor(() => expect(result.current.isInitialized).toBe(true));

    expect(nativeBoostAI.setLanguageCode).toHaveBeenCalledWith('nb-NO');
    expect(nativeBoostAI.setUserToken).toHaveBeenCalledWith('tok');
    expect(nativeBoostAI.initialize).toHaveBeenCalledWith('sdk.boost.ai');
    const order = (fn: jest.MockInstance<unknown, any[]>) => fn.mock.invocationCallOrder[0];
    expect(order(nativeBoostAI.setLanguageCode)).toBeLessThan(order(nativeBoostAI.initialize));
    // After: initialize with a new domain resets the conversation, which clears the token
    expect(order(nativeBoostAI.setUserToken)).toBeGreaterThan(order(nativeBoostAI.initialize));
    expect(result.current.config).toBe(fixtureConfig);
    expect(result.current.error).toBeNull();
    expect(nativeBoostAI.start).not.toHaveBeenCalled();
  });

  it('does not touch language/user token when not given', async () => {
    const { result } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai' }));
    await waitFor(() => expect(result.current.isInitialized).toBe(true));
    expect(nativeBoostAI.setLanguageCode).not.toHaveBeenCalled();
    expect(nativeBoostAI.setUserToken).not.toHaveBeenCalled();
  });

  it('applies customConfig after initialize and exposes it as config', async () => {
    const customConfig: ChatConfig = {
      chatPanel: {
        header: { filters: { filterValues: ['customer'] } },
        settings: { startLanguage: 'nb-NO' },
      },
    };
    const { result } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai', customConfig }));
    await waitFor(() => expect(result.current.isInitialized).toBe(true));

    expect(nativeBoostAI.setCustomConfig).toHaveBeenCalledWith(customConfig);
    expect(nativeBoostAI.setCustomConfig.mock.invocationCallOrder[0]).toBeGreaterThan(
      nativeBoostAI.initialize.mock.invocationCallOrder[0]
    );
    expect(result.current.config).toBe(customConfig);
  });

  it('autoStart starts a conversation (null options) and stores the conversation id', async () => {
    const { result } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai', autoStart: true }));
    await waitFor(() => expect(result.current.conversationId).toBe('conv-1'));
    expect(nativeBoostAI.start).toHaveBeenCalledWith(null);
  });

  it('surfaces an initialize rejection as error', async () => {
    const failure = Object.assign(new Error('network'), { code: 'E_INIT' });
    nativeBoostAI.initialize.mockRejectedValueOnce(failure);
    const { result } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai' }));
    await waitFor(() => expect(result.current.error).toBe(failure));
    expect(result.current.isInitialized).toBe(false);
  });

  it('refreshes conversationId on the conversationIdChanged UI event', async () => {
    const { result } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai' }));
    await waitFor(() => expect(result.current.isInitialized).toBe(true));
    expect(result.current.conversationId).toBeNull();

    nativeBoostAI.getConversationId.mockResolvedValueOnce('conv-changed');
    await emitUIEvent('conversationIdChanged');
    await waitFor(() => expect(result.current.conversationId).toBe('conv-changed'));
  });

  it('ignores other UI events', async () => {
    const { result } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai' }));
    await waitFor(() => expect(result.current.isInitialized).toBe(true));
    await emitUIEvent('chatPanelOpened');
    await flush();
    expect(nativeBoostAI.getConversationId).not.toHaveBeenCalled();
  });

  it('start/resume/stop/sendMessage/resetConversation forward and track conversationId', async () => {
    const { result } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai' }));
    await waitFor(() => expect(result.current.isInitialized).toBe(true));

    await act(async () => {
      await expect(result.current.start()).resolves.toBe(fixtureMessage);
    });
    expect(nativeBoostAI.start).toHaveBeenCalledWith(null);
    expect(result.current.conversationId).toBe('conv-1');

    await act(() => result.current.resetConversation());
    expect(nativeBoostAI.resetConversation).toHaveBeenCalledTimes(1);
    expect(result.current.conversationId).toBeNull();

    nativeBoostAI.getConversationId.mockResolvedValueOnce('conv-resumed');
    await act(async () => {
      await result.current.resume();
    });
    expect(nativeBoostAI.resume).toHaveBeenCalledWith(null);
    expect(result.current.conversationId).toBe('conv-resumed');

    await act(async () => {
      await result.current.sendMessage('Hi');
      await result.current.stop();
    });
    expect(nativeBoostAI.sendMessage).toHaveBeenCalledWith('Hi');
    expect(nativeBoostAI.stop).toHaveBeenCalledTimes(1);
  });

  it('unsubscribes from UI events on unmount', async () => {
    const { result, unmount } = await renderHook(() => useBoostAI({ domain: 'sdk.boost.ai' }));
    await waitFor(() => expect(result.current.isInitialized).toBe(true));
    await unmount();
    expect(nativeBoostAI.removeListeners).toHaveBeenCalledWith(1);
  });

  // BUG (reported, not fixed): `customConfig` is an effect dependency compared by identity. The
  // common call style `useBoostAI({ domain, customConfig: { ... } })` creates a new object every
  // render, and the hook's own setState after initialize causes a re-render → the effect re-runs →
  // initialize + setCustomConfig are called again, forever. Remove `.failing` once the hook
  // stabilises the dependency (e.g. JSON key / ref) or documents that callers must memoise.
  it('initializes once when customConfig is passed as an inline object', async () => {
    await renderHook(() =>
      useBoostAI({
        domain: 'sdk.boost.ai',
        customConfig: { chatPanel: { settings: { startLanguage: 'nb-NO' } } },
      })
    );
    for (let i = 0; i < 5; i++) {
      await flush();
    }
    // Today the render loop never settles, so the first act() flush never resolves and the test
    // hits its (short) timeout; if it did settle, initialize would have been called more than once.
    expect(nativeBoostAI.initialize).toHaveBeenCalledTimes(1);
  }, 1000);
});

describe('useBoostAIMessages', () => {
  it('loads the initial messages and appends onMessageReceived messages', async () => {
    // Keep getMessages pending: the (async) render flushes promises that are already settled
    let resolveInitial: (v: APIMessage[]) => void = () => {};
    nativeBoostAI.getMessages.mockImplementationOnce(
      () => new Promise<APIMessage[]>((resolve) => (resolveInitial = resolve))
    );
    const { result } = await renderHook(() => useBoostAIMessages());
    expect(result.current.isLoading).toBe(true);
    await act(async () => resolveInitial([fixtureMessage]));
    await waitFor(() => expect(result.current.isLoading).toBe(false));
    expect(result.current.messages).toEqual([fixtureMessage]);

    const incoming: APIMessage = { postedId: 7 };
    await emitMessage(incoming);
    expect(result.current.messages).toEqual([fixtureMessage, incoming]);
  });

  it('fetchInitial: false skips getMessages and is not loading', async () => {
    const { result } = await renderHook(() => useBoostAIMessages({ fetchInitial: false }));
    expect(result.current.isLoading).toBe(false);
    await flush();
    expect(nativeBoostAI.getMessages).not.toHaveBeenCalled();
    expect(result.current.messages).toEqual([]);
  });

  it('exposes a getMessages rejection as error', async () => {
    const failure = new Error('no conversation');
    nativeBoostAI.getMessages.mockRejectedValueOnce(failure);
    const { result } = await renderHook(() => useBoostAIMessages());
    await waitFor(() => expect(result.current.error).toBe(failure));
    expect(result.current.isLoading).toBe(false);
  });

  it('stops listening on unmount', async () => {
    const { result, unmount } = await renderHook(() => useBoostAIMessages({ fetchInitial: false }));
    await unmount();
    expect(nativeBoostAI.removeListeners).toHaveBeenCalledWith(1);
    await emitMessage({ postedId: 1 });
    expect(result.current.messages).toEqual([]);
  });

  // BUG (minor, reported): a message event that arrives while the initial getMessages() is still
  // pending is overwritten when the initial list resolves (setMessages(initial) replaces state).
  it('keeps a message received before the initial fetch resolves', async () => {
    let resolveInitial: (v: APIMessage[]) => void = () => {};
    nativeBoostAI.getMessages.mockImplementationOnce(
      () => new Promise<APIMessage[]>((resolve) => (resolveInitial = resolve))
    );
    const { result } = await renderHook(() => useBoostAIMessages());
    const early: APIMessage = { postedId: 99 };
    await emitMessage(early);
    await act(async () => resolveInitial([fixtureMessage]));
    expect(result.current.messages).toContainEqual(early);
  });
});

describe('useBoostAIEvents', () => {
  it('calls back with detail only for the subscribed event', async () => {
    const cb = jest.fn();
    await renderHook(() => useBoostAIEvents('filterValuesChanged', cb));
    await emitUIEvent('chatPanelOpened');
    await emitUIEvent('filterValuesChanged', ['a', 'b']);
    expect(cb).toHaveBeenCalledTimes(1);
    expect(cb).toHaveBeenCalledWith(['a', 'b']);
  });

  it('accepts an array of event types', async () => {
    const cb = jest.fn();
    const types: BoostAIEvent[] = ['chatPanelOpened', 'chatPanelClosed'];
    await renderHook(() => useBoostAIEvents(types, cb));
    await emitUIEvent('chatPanelOpened');
    await emitUIEvent('messageSent');
    await emitUIEvent('chatPanelClosed');
    expect(cb).toHaveBeenCalledTimes(2);
  });

  it('unsubscribes on unmount', async () => {
    const cb = jest.fn();
    const { unmount } = await renderHook(() => useBoostAIEvents('chatPanelOpened', cb));
    await unmount();
    await emitUIEvent('chatPanelOpened');
    expect(cb).not.toHaveBeenCalled();
  });
});

describe('useBoostAIAllEvents', () => {
  it('receives (event, detail) for every UI event', async () => {
    const cb = jest.fn();
    await renderHook(() => useBoostAIAllEvents(cb));
    await emitUIEvent('externalLinkClicked', 'https://boost.ai');
    await emitUIEvent('chatPanelMinimized');
    expect(cb.mock.calls).toEqual([
      ['externalLinkClicked', 'https://boost.ai'],
      ['chatPanelMinimized', undefined],
    ]);
  });
});
