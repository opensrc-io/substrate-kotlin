import { test } from "node:test";
import assert from "node:assert/strict";
import { PageLifetime } from "../src/pageLifetime.ts";

test("navigation closes each live operation once and disconnects observers", async () => {
  const page = new PageLifetime();
  const closed = [];
  const open = (id) => page.acquire(Promise.resolve({ close: () => closed.push(id) }));
  const finished = await open("done");
  const active = await open("stream");
  page.onClose(() => closed.push("observer"));
  page.release(finished);
  page.close();
  page.release(active);
  page.close();
  assert.deepEqual(closed, ["done", "stream", "observer"]);
});

test("a connection that completes after navigation is discarded", async () => {
  const page = new PageLifetime();
  let closed = false;
  const handshake = page.acquire(Promise.resolve({ close: () => { closed = true; } }));
  page.close();
  await assert.rejects(handshake, /Page was closed/);
  assert.equal(closed, true);
});
