// Whether the subscription belongs to this server. After a new start with an
// empty database on the same address, the server has another key, and the push
// service refuses its messages for the old subscription.
function isFor(sub, pub) {
  const key = sub.options?.applicationServerKey;
  if (!key) return true;
  const text = btoa(String.fromCharCode(...new Uint8Array(key)));
  return (
    text.replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "") === pub
  );
}

// A browser grant alone does not mean this account opted in on this device.
export async function reconcilePush({
  account,
  storage,
  permission,
  manager,
  save,
  current,
  manual = false,
}) {
  const owner = account.pub + ":" + account.me.id;
  const key = "pairlist.push.owner";
  if (!current()) return;
  if (!manual && !account.pushEnabled && storage.getItem(key) !== owner) return;
  if (account.pushEnabled) storage.setItem(key, owner);
  if (permission() !== "granted") return "permission";
  const push = await manager();
  let sub = await push.getSubscription();
  if (!current()) return;
  if (sub && !isFor(sub, account.pub)) {
    await sub.unsubscribe();
    sub = null;
  }
  if (!sub)
    sub = await push.subscribe({
      userVisibleOnly: true,
      applicationServerKey: account.pub,
    });
  if (!current()) return;
  await save({ sub, userId: account.me.id });
  if (!current()) return;
  storage.setItem(key, owner);
  return "ready";
}
