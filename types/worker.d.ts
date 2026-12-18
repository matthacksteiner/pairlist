// Globals of the service worker in `public/sw.js`. The `webworker` library
// types `self` as any worker, so this adds what a service worker has.

interface WorkerGlobalScope {
  readonly clients: Clients;
  readonly registration: ServiceWorkerRegistration;
  skipWaiting(): Promise<void>;
  onpush: ((ev: PushEvent) => any) | null;
  onnotificationclick: ((ev: NotificationEvent) => any) | null;
  addEventListener<K extends keyof ServiceWorkerGlobalScopeEventMap>(
    type: K,
    listener: (ev: ServiceWorkerGlobalScopeEventMap[K]) => any,
    options?: boolean | AddEventListenerOptions,
  ): void;
  /** When a task is due, as the notification shows it. */
  dueText(due: string, alarm?: number | null, now?: Date): string;
}

declare var clients: Clients;

interface NotificationOptions {
  /** Alerts again when a notification with the same tag replaces another. */
  renotify?: boolean;
}
