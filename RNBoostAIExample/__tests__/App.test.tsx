/**
 * Smoke test: the example app renders, initializes the SDK through the library's JS wrapper (against
 * the mocked TurboModule, see jest.config.js) and switches tabs.
 *
 * @format
 */

import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import { Text, TouchableOpacity } from 'react-native';
import { nativeBoostAI } from '../../src/__tests__/__support__/nativeBoostAIMock';
import App from '../App';

const textOf = (node: ReactTestRenderer.ReactTestInstance): string =>
  node.children.map((c) => (typeof c === 'string' ? c : textOf(c))).join('');

const shownTexts = (renderer: ReactTestRenderer.ReactTestRenderer): string[] =>
  renderer.root.findAllByType(Text).map(textOf);

async function renderApp(): Promise<ReactTestRenderer.ReactTestRenderer> {
  let renderer: ReactTestRenderer.ReactTestRenderer | undefined;
  await ReactTestRenderer.act(async () => {
    renderer = ReactTestRenderer.create(<App />);
  });
  return renderer!;
}

test('initializes the SDK on launch and shows the bench', async () => {
  const renderer = await renderApp();

  expect(nativeBoostAI.initialize).toHaveBeenCalledWith('sdk.boost.ai');
  expect(nativeBoostAI.setLanguageCode).toHaveBeenCalledWith('en-US');
  const texts = shownTexts(renderer);
  expect(texts).toContain('● ready');
  expect(texts.some((t) => t.includes('SDK initialized'))).toBe(true);

  await ReactTestRenderer.act(async () => renderer.unmount());
});

test('opens the parity suite tab', async () => {
  const renderer = await renderApp();
  const parityTab = renderer.root
    .findAllByType(TouchableOpacity)
    .find((tab) => textOf(tab) === 'PARITY');
  expect(parityTab).toBeDefined();

  await ReactTestRenderer.act(async () => parityTab!.props.onPress());

  expect(shownTexts(renderer)).toContain('Run parity suite');
  await ReactTestRenderer.act(async () => renderer.unmount());
});
