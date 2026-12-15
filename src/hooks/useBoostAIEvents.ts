/**
 * useBoostAIEvents hook
 * Subscribe to specific UI events
 */

import { useEffect, useRef } from 'react';
import { BoostAI } from '../BoostAIModule';
import type { BoostAIEvent } from '../types';

/**
 * Hook to subscribe to specific UI events
 *
 * @example
 * ```tsx
 * useBoostAIEvents('chatPanelOpened', () => {
 *   console.log('Chat opened!');
 * });
 *
 * useBoostAIEvents('messageSent', () => {
 *   console.log('Message sent!');
 * });
 * ```
 */
export function useBoostAIEvents(
  eventType: BoostAIEvent | BoostAIEvent[],
  callback: (detail?: any) => void
): void {
  // Keep the latest callback without re-subscribing, and key the subscription on the event
  // names' value so inline arrays/arrow functions don't resubscribe on every render.
  const callbackRef = useRef(callback);
  callbackRef.current = callback;
  const eventKey = (Array.isArray(eventType) ? eventType : [eventType]).join('|');

  useEffect(() => {
    const eventTypes = eventKey.split('|');

    const subscription = BoostAI.addUIEventListener((event) => {
      if (eventTypes.includes(event.event)) {
        callbackRef.current(event.detail);
      }
    });

    return () => {
      subscription.remove();
    };
  }, [eventKey]);
}

/**
 * Hook to subscribe to all UI events
 *
 * @example
 * ```tsx
 * useBoostAIAllEvents((event, detail) => {
 *   console.log('Event:', event, 'Detail:', detail);
 * });
 * ```
 */
export function useBoostAIAllEvents(
  callback: (event: BoostAIEvent, detail?: any) => void
): void {
  const callbackRef = useRef(callback);
  callbackRef.current = callback;

  useEffect(() => {
    const subscription = BoostAI.addUIEventListener((eventData) => {
      callbackRef.current(eventData.event, eventData.detail);
    });

    return () => {
      subscription.remove();
    };
  }, []);
}
