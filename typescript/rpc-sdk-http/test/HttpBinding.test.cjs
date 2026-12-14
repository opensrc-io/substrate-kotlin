const assert = require("node:assert/strict");
const test = require("node:test");
const { GatewayHttpError, HttpBinding } = require("../dist");

test("request-response uses the conventional projected operation path", async () => {
  let request;
  const binding = new HttpBinding({
    url: "https://example.test/api/product-web",
    requestHeaders: { Authorization: "Bearer token" },
    fetch: async (url, options) => {
      request = { url, options };
      return new Response('{"accepted":true}', {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    },
  });

  const result = await binding.requestResponse("productAccess/filter", { ids: ["42"] });

  assert.deepEqual(result, { accepted: true });
  assert.equal(request.url, "https://example.test/api/product-web/productAccess/filter");
  assert.equal(request.options.headers.get("Authorization"), "Bearer token");
  assert.equal(request.options.body, '{"ids":["42"]}');
});

test("request-stream decodes NDJSON across transport chunks", async () => {
  const encoder = new TextEncoder();
  const body = new ReadableStream({
    start(controller) {
      controller.enqueue(encoder.encode('{"type":"next","data":{"id":'));
      controller.enqueue(encoder.encode('"42"}}\n{"type":"complete"}\n'));
      controller.close();
    },
  });
  const binding = new HttpBinding({
    url: "https://example.test/api/product-web",
    fetch: async () => new Response(body, { status: 200 }),
  });

  const values = [];
  for await (const value of binding.requestStream("sales/listProducts")) values.push(value);

  assert.deepEqual(values, [{ id: "42" }]);
});

test("gateway error objects retain status and stable failure code", async () => {
  const binding = new HttpBinding({
    url: "https://example.test/api/product-web",
    fetch: async () => new Response('{"code":"unauthorized","message":"Authentication required"}', {
      status: 401,
      headers: { "Content-Type": "application/json" },
    }),
  });

  await assert.rejects(
    binding.requestResponse("productAccess/filter", {}),
    (error) => error instanceof GatewayHttpError && error.status === 401 && error.failure.code === "unauthorized",
  );
});

for (const [reason, event] of [["consumer exits", '{"type":"next","data":1}'], ["bad JSON", "{"]]) {
  test(`cancels the HTTP reader when ${reason}`, async () => {
    let cancelled = false;
    const body = new ReadableStream({
      start(controller) { controller.enqueue(new TextEncoder().encode(event + "\n")); },
      cancel() { cancelled = true; },
    });
    const binding = new HttpBinding({ url: "/api", fetch: async () => new Response(body) });
    async function consume() {
      for await (const item of binding.requestStream("items")) {
        assert.equal(item, 1);
        break;
      }
    }
    if (reason === "bad JSON") await assert.rejects(consume(), /invalid NDJSON/);
    else await consume();
    assert.equal(cancelled, true);
    assert.equal(body.locked, false);
  });
}

test("closing cancels outstanding fetches and rejects future exchanges", async () => {
  const binding = new HttpBinding({
    url: "/api",
    fetch: (_, { signal }) => new Promise((_, reject) => {
      signal.addEventListener("abort", () => reject(signal.reason));
    }),
  });
  const pending = binding.requestResponse("items");
  await new Promise(resolve => setImmediate(resolve));
  binding.close();
  await assert.rejects(pending, { name: "AbortError" });
  await assert.rejects(binding.requestResponse("items"), /closed/);
});
