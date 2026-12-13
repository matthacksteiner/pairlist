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
