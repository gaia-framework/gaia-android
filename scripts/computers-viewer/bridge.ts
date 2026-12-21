export function connectDesktopBridge(receive: (data: unknown) => void) {
  let port: MessagePort | undefined;
  const send = (value: object) => port?.postMessage(JSON.stringify(value));

  function connect(event: MessageEvent) {
    // Android WebView.postWebMessage has no sender window or web origin.
    // A page calling window.postMessage supplies a sender, even on this same origin.
    if (!event.isTrusted || event.source !== null || event.origin !== '') return;
    if (event.data !== 'gaia-desktop' || event.ports.length !== 1) return;

    window.removeEventListener('message', connect);
    port = event.ports[0];
    port.onmessage = message => receive(message.data);
    send({ type: 'ready' });
  }

  if (location.href !== 'https://gaia-desktop.local/index.html') {
    throw new Error('The desktop viewer requires its Android WebView host.');
  }
  window.addEventListener('message', connect);
  return send;
}
