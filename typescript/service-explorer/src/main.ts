import { RSocketBinding, RSocketSdk } from "@opensrc/substrate-rpc-sdk-rsocket";
import {
  IActuatorSdk,
  type LogTailEntry,
  type OperationDescription,
  type ServiceCatalog,
  type ServiceDescription,
  type TypeDescription,
} from "./generated/IActuator";
import { createJsonInput, exampleValue, pretty, typeLabel, type SchemaContext } from "./schemaForms";
import { PageLifetime } from "./pageLifetime";
import { styles } from "./styles";

type ServiceKind = "manager" | "engine" | "access" | "utility" | "unclassified";
interface CatalogService { readonly service: ServiceDescription; readonly index: number; readonly kind: ServiceKind }

function connectActuator(): Promise<IActuatorSdk> {
  const scheme = location.protocol === "https:" ? "wss:" : "ws:";
  return RSocketSdk.connect(IActuatorSdk, `${scheme}//${location.host}`);
}

let page = new PageLifetime();
const appElement = document.querySelector<HTMLElement>("#app");
if (!appElement) throw new Error("Missing #app element");
const app: HTMLElement = appElement;
let activeLogClient: IActuatorSdk | undefined;
let logConnectionGeneration = 0;
window.addEventListener("pagehide", () => page.close());
window.addEventListener("pageshow", (event) => { if (event.persisted) location.reload(); });
document.head.append(Object.assign(document.createElement("style"), { textContent: styles }));

void start();

async function start(): Promise<void> {
  let actuator: IActuatorSdk | undefined;
  try {
    actuator = await connectActuator();
    const catalog = await actuator.catalog();
    const render = () => renderRoute(catalog);
    window.addEventListener("hashchange", render);
    app.addEventListener("click", (event) => navigateFromServiceCard(event, render));
    render();
  } catch (error) {
    chrome(undefined, `<div class="empty">${escapeHtml(messageOf(error))}</div>`);
  } finally {
    actuator?.close();
  }
}

function navigateFromServiceCard(event: MouseEvent, render: () => void): void {
  if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
  if (!(event.target instanceof Element)) return;
  const card = event.target.closest<HTMLAnchorElement>(".service-card[href]");
  const destination = card?.getAttribute("href");
  if (!card || !destination || typeof document.startViewTransition !== "function") return;

  event.preventDefault();
  card.classList.add("transition-source");
  document.startViewTransition(() => {
    history.pushState(null, "", destination);
    render();
  });
}

function renderRoute(catalog: ServiceCatalog): void {
  page.close();
  page = new PageLifetime();
  logConnectionGeneration += 1;
  activeLogClient = undefined;
  const match = /^#\/services\/(.+)$/.exec(location.hash);
  const service = match && catalog.services.find((item) => item.address === decodeURIComponent(match[1]));
  if (service) renderService(catalog, service);
  else renderCatalog(catalog);
}

function chrome(catalog: ServiceCatalog | undefined, body: string): void {
  const host = catalog ? `<div class="host-name">${escapeHtml(catalog.name)}</div>` : "";
  app.innerHTML = `<div class="shell"><header class="topbar"><div class="brand"><span class="mark">Substrate</span> Service Explorer</div>${host}</header><main>${body}</main></div>`;
}

function renderCatalog(catalog: ServiceCatalog): void {
  const services = catalog.services.map((service, index): CatalogService => ({
    service,
    index,
    kind: serviceKind(service),
  }));
  const managers = services.filter(({ kind }) => kind === "manager");
  const engines = services.filter(({ kind }) => kind === "engine");
  const access = services.filter(({ kind }) => kind === "access");
  const utilities = services.filter(({ kind }) => kind === "utility");
  const unclassified = services.filter(({ kind }) => kind === "unclassified");
  const architecture = `
    ${renderArchitectureLayer("Client / UI", [], "client-layer", "Client applications will appear here")}
    ${renderArchitectureLayer("Business<br>Logic", [managers, engines], "business-layer", "No managers or engines registered")}
    ${renderArchitectureLayer("Resource<br>Access", [access], "access-layer", "No access services registered")}
    <aside class="utilities-layer">
      <div class="utilities-label">Utilities</div>
      <div class="utilities-content">${utilities.length > 0
        ? utilities.map(renderServiceCard).join("")
        : `<div class="layer-placeholder">Utilities will appear here</div>`}</div>
    </aside>
    ${renderArchitectureLayer("Resources", [], "resources-layer", "Resources will appear here")}
    ${unclassified.length > 0 ? renderArchitectureLayer("Unclassified", [unclassified], "unclassified-layer", "") : ""}`;

  chrome(catalog, `
    <div class="eyebrow">Static architecture</div>
    <h1>${escapeHtml(catalog.name)}</h1>
    <p class="lede">Explore the running system by layer. Select a service component to inspect its contract and invoke its operations.</p>
    <section class="architecture" aria-label="Service architecture">${architecture}</section>`);

  void loadServiceStatuses(catalog);
}

function renderArchitectureLayer(
  label: string,
  rows: readonly CatalogService[][],
  className: string,
  placeholder: string,
): string {
  const populatedRows = rows.filter((row) => row.length > 0);
  return `
    <section class="architecture-layer ${className}">
      <div class="layer-label">${label}</div>
      <div class="layer-content">${populatedRows.length > 0 ? populatedRows.map((row) => `
        <div class="service-row">${row.map(renderServiceCard).join("")}</div>`).join("") : `
        <div class="layer-placeholder">${escapeHtml(placeholder)}</div>`}
      </div>
    </section>`;
}

function renderServiceCard({ service, index, kind }: CatalogService): string {
  const operationCount = visibleOperations(service).length;
  return `
    <a class="service-card ${kind}" data-service-index="${index}" href="#/services/${encodeURIComponent(service.address)}" title="${escapeHtml(service.address)}">
      <h2>${escapeHtml(service.name)}</h2>
      <span class="service-operation-count">${operationCount} operation${operationCount === 1 ? "" : "s"}</span>
      <span class="service-status">Checking</span>
    </a>`;
}

function serviceKind(service: ServiceDescription): ServiceKind {
  if (service.kind === "utility") return "utility";
  const name = service.name.replace(/^I(?=[A-Z])/, "");
  if (/Manager$/i.test(name)) return "manager";
  if (/Engine$/i.test(name)) return "engine";
  if (/Access$/i.test(name)) return "access";
  return "unclassified";
}

function serviceTypeLabel(kind: ServiceKind): string {
  switch (kind) {
    case "manager": return "Business Logic · Manager";
    case "engine": return "Business Logic · Engine";
    case "access": return "Resource Access";
    case "utility": return "Utility";
    case "unclassified": return "Unclassified Service";
  }
}

function renderService(catalog: ServiceCatalog, service: ServiceDescription): void {
  const kind = serviceKind(service);
  chrome(catalog, `
    <div class="service-page ${kind}">
      <a class="back" href="#/">← All service components</a>
      <section class="service-surface">
        <header class="service-head">
          <div><div class="eyebrow">${escapeHtml(serviceTypeLabel(kind))}</div><h1>${escapeHtml(service.name)}</h1></div>
          <div class="service-meta"><span class="stereotype">RSocket endpoint</span><span class="address">${escapeHtml(service.address)}</span></div>
        </header>
        <form class="implementation-controls" aria-label="Implementation selection" hidden></form>
        <div class="service-contract">
          <div class="operations-intro">
            <div><div class="eyebrow">Contract</div><h2>Operations</h2></div>
            <p>Select an operation to configure and invoke it.</p>
          </div>
          <section class="operations" aria-label="Operations"></section>
        </div>
        <section class="service-logs" aria-label="Application logs">
          <div class="logs-intro">
            <div><div class="eyebrow">Actuator</div><h2>Application logs</h2></div>
            <div class="logs-controls"><span class="logs-status">Connecting</span><button class="logs-refresh" type="button">Reconnect</button></div>
          </div>
          <div class="log-stream" role="log" aria-live="polite"><div class="log-empty">Connecting to retained service logs…</div></div>
        </section>
      </section>
    </div>`);

  connectImplementationControls(catalog, service);
  connectServiceLogs(service);
  const container = app.querySelector<HTMLElement>(".operations");
  if (!container) return;
  const definitions = new Map(service.types.map((definition) => [definition.name, definition]));
  const operations = visibleOperations(service);
  if (operations.length === 0) {
    container.innerHTML = `<div class="empty">This service does not declare any RPC operations.</div>`;
    return;
  }
  for (const operation of operations) container.append(renderOperation(service, operation, definitions));
}

function connectImplementationControls(catalog: ServiceCatalog, service: ServiceDescription): void {
  const scope = page;
  const form = app.querySelector<HTMLFormElement>(".implementation-controls");
  if (!form) return;
  let busy = false;
  const render = () => {
    const implementations = catalog.implementations?.filter((item) => item.serviceInterface === service.address) ?? [];
    form.hidden = implementations.length === 0;
    if (form.hidden) return;
    const active = implementations.find((item) => item.active)?.tag;
    const actuator = catalog.services.find((item) => item.address === IActuatorSdk.address);
    const canSwitch = implementations.length >= 2 && actuator?.operations.some((op) => op.name === "setActiveImplementation");
    form.innerHTML = `
      <label for="implementation-tag">Implementation</label>
      <select id="implementation-tag" name="tag" ${canSwitch ? "" : "disabled"}>
        ${implementations.map((item) => `<option value="${escapeHtml(item.tag)}" ${item.active ? "selected" : ""}>${escapeHtml(item.tag)}</option>`).join("")}
      </select>
      <button type="submit" ${canSwitch ? "" : "disabled"}>Make active</button>
      <button type="button" class="implementation-refresh">Refresh</button>
      <span class="implementation-status" role="status">Active: ${escapeHtml(active ?? "Unknown")}</span>`;
    form.querySelector(".implementation-refresh")?.addEventListener("click", () => void update());
  };
  const update = async (tag?: string) => {
    if (busy) return;
    busy = true;
    form.querySelectorAll<HTMLButtonElement | HTMLSelectElement>("button, select").forEach((control) => control.disabled = true);
    let actuator: IActuatorSdk | undefined;
    try {
      actuator = await scope.acquire(connectActuator());
      const updated = tag === undefined ? await actuator.catalog() : await actuator.setActiveImplementation({ serviceInterface: service.address, tag });
      if (scope.closed) return;
      Object.assign(catalog, updated);
      if (form.isConnected) render();
    } catch (error) {
      if (form.isConnected) {
        render();
        const status = form.querySelector<HTMLElement>(".implementation-status");
        if (status) status.textContent = messageOf(error);
      }
    } finally {
      busy = false;
      scope.release(actuator);
    }
  };
  form.addEventListener("submit", (event) => {
    event.preventDefault();
    const select = form.querySelector<HTMLSelectElement>("select");
    if (select) void update(select.value);
  });
  render();
  void update();
}

function connectServiceLogs(service: ServiceDescription): void {
  const scope = page;
  const stream = app.querySelector<HTMLElement>(".log-stream");
  const status = app.querySelector<HTMLElement>(".logs-status");
  const reconnect = app.querySelector<HTMLButtonElement>(".logs-refresh");
  if (!stream || !status || !reconnect) return;

  const entries = new Map<number, LogTailEntry>();
  const connect = async () => {
    const current = ++logConnectionGeneration;
    scope.release(activeLogClient);
    activeLogClient = undefined;
    entries.clear();
    stream.innerHTML = `<div class="log-empty">Connecting to retained service logs…</div>`;
    setLogStatus(status, "Connecting");
    reconnect.disabled = true;

    let actuator: IActuatorSdk | undefined;
    try {
      actuator = await scope.acquire(connectActuator());
      if (current !== logConnectionGeneration) {
        return;
      }
      activeLogClient = actuator;
      reconnect.disabled = false;
      setLogStatus(status, "Live", "live");
      stream.innerHTML = `<div class="log-empty">Waiting for application logs from ${escapeHtml(service.name)}…</div>`;

      for await (const entry of actuator.logTail(service.address)) {
        if (current !== logConnectionGeneration) break;
        entries.set(entry.sequence, entry);
        while (entries.size > 500) entries.delete(Math.min(...entries.keys()));
        renderServiceLogs(stream, service, [...entries.values()].sort((left, right) => left.sequence - right.sequence));
      }
      if (current === logConnectionGeneration) setLogStatus(status, "Ended", "reconnecting");
    } catch (error) {
      if (current === logConnectionGeneration) {
        reconnect.disabled = false;
        setLogStatus(status, "Unavailable", "reconnecting");
        stream.innerHTML = `<div class="log-empty">${escapeHtml(messageOf(error))}</div>`;
      }
    } finally {
      scope.release(actuator);
      if (activeLogClient === actuator) activeLogClient = undefined;
    }
  };

  reconnect.addEventListener("click", () => void connect());
  void connect();
}

function setLogStatus(element: HTMLElement, label: string, state = ""): void {
  element.textContent = label;
  element.className = `logs-status ${state}`.trim();
}

function renderServiceLogs(
  container: HTMLElement,
  service: ServiceDescription,
  entries: readonly LogTailEntry[],
): void {
  container.innerHTML = entries.map((entry) => {
    const severity = entry.severity.toLowerCase();
    const implementation = entry.serviceClassName?.split(".").pop() ?? service.name;
    const tag = [implementation, ...entry.path].filter(Boolean).join(".");
    return `<div class="log-entry">
      <span class="log-time">${escapeHtml(logTimestamp(entry.timestampEpochMilliseconds))}</span>
      <span class="log-severity ${escapeHtml(severity)}">${escapeHtml(entry.severity)}</span>
      <span class="log-tag" title="${escapeHtml(tag)}">${escapeHtml(tag)}</span>
      <span class="log-message">${escapeHtml(entry.message)}</span>
      ${entry.throwable ? `<pre class="log-throwable">${escapeHtml(entry.throwable)}</pre>` : ""}
    </div>`;
  }).join("");
  container.scrollTop = container.scrollHeight;
}

function logTimestamp(epochMilliseconds: number): string {
  const date = new Date(epochMilliseconds);
  return `${date.toLocaleTimeString([], { hour12: false })}.${String(date.getMilliseconds()).padStart(3, "0")}`;
}

function visibleOperations(service: ServiceDescription): readonly OperationDescription[] {
  return service.operations;
}

async function loadServiceStatuses(catalog: ServiceCatalog): Promise<void> {
  const scope = page;
  let actuator: IActuatorSdk | undefined;
  try {
    actuator = await scope.acquire(connectActuator());
    const health = await actuator.health();
    if (scope.closed) return;
    const byService = new Map(health.services.filter((service) => service.active !== false).map((service) => [service.serviceInterface, service]));
    for (const card of app.querySelectorAll<HTMLElement>(".service-card[data-service-index]")) {
      const service = catalog.services[Number(card.dataset.serviceIndex)];
      const pill = card.querySelector<HTMLElement>(".service-status");
      if (!service || !pill) continue;
      const status = byService.get(service.address);
      if (!status) setServiceStatus(pill, "Unknown", "unknown");
      else if (!status.live) setServiceStatus(pill, "Not live", "unavailable", status.detail);
      else if (!status.ready) setServiceStatus(pill, "Starting", "starting", status.detail);
      else setServiceStatus(pill, "Ready", "ready", status.detail);
    }
  } catch {
    if (scope.closed) return;
    for (const pill of app.querySelectorAll<HTMLElement>(".service-status")) {
      setServiceStatus(pill, "Offline", "unavailable");
    }
  } finally {
    scope.release(actuator);
  }
}

function setServiceStatus(
  pill: HTMLElement,
  label: string,
  state: "unknown" | "ready" | "starting" | "unavailable",
  detail?: string | null,
): void {
  pill.textContent = label;
  pill.className = `service-status ${state}`;
  if (detail) pill.title = detail;
  else pill.removeAttribute("title");
}

function renderOperation(
  service: ServiceDescription,
  operation: OperationDescription,
  definitions: ReadonlyMap<string, TypeDescription>,
): HTMLElement {
  const scope = page;
  const article = document.createElement("details");
  article.className = "operation";
  const context: SchemaContext = { definitions, parameters: new Map() };
  const inputType = operation.parameterName ? typeLabel(operation.request) : "";
  const returnType = operation.interaction === "requestStream"
    ? `Flow<${typeLabel(operation.response)}>`
    : typeLabel(operation.response);
  const responseExample = exampleValue(operation.response, context);
  article.innerHTML = `
    <summary class="operation-head"><span class="operation-signature"><span class="operation-name">${escapeHtml(operation.name)}</span><span class="signature-punctuation">(</span><span class="signature-type">${escapeHtml(inputType)}</span><span class="signature-punctuation">) : </span><span class="signature-type">${escapeHtml(returnType)}</span></span><span class="interaction-label">${interactionLabel(operation.interaction)}</span></summary>
    <div class="operation-body">
      <section class="request"><div class="panel-title"><span>Request</span><span class="type-label">${escapeHtml(typeLabel(operation.request))}</span></div><div class="form"></div><div class="invoke-controls"><button class="invoke" type="button">Invoke <span>→</span></button><span class="status">Example</span></div></section>
      <section class="response"><div class="panel-title"><span>Response</span></div><div class="result muted"></div></section>
    </div>`;

  const form = article.querySelector<HTMLElement>(".form")!;
  const button = article.querySelector<HTMLButtonElement>(".invoke")!;
  const operationBody = article.querySelector<HTMLElement>(".operation-body")!;
  const response = article.querySelector<HTMLElement>(".response")!;
  const result = article.querySelector<HTMLElement>(".result")!;
  const status = article.querySelector<HTMLElement>(".status")!;
  if (operation.interaction === "requestStream") appendStreamEvent(result, 0, responseExample);
  else renderResponseValue(result, responseExample);
  let readRequest = (): unknown => undefined;
  if (operation.parameterName) {
    const input = createJsonInput(operation.request, context, operation.parameterName);
    form.append(input.element);
    readRequest = input.read;
  } else {
    form.innerHTML = `<p class="address">This operation has no request body.</p>`;
  }

  let responseHeightPending = false;
  const syncResponseHeight = (): void => {
    if (responseHeightPending || !article.open) return;
    responseHeightPending = true;
    requestAnimationFrame(() => {
      responseHeightPending = false;
      const title = response.querySelector<HTMLElement>(".panel-title")!;
      const responseStyle = getComputedStyle(response);
      const titleStyle = getComputedStyle(title);
      const chromeHeight = parseFloat(responseStyle.paddingTop)
        + parseFloat(responseStyle.paddingBottom)
        + title.offsetHeight
        + parseFloat(titleStyle.marginBottom);
      const naturalHeight = chromeHeight + result.scrollHeight;
      operationBody.style.setProperty("--response-height", `${Math.max(250, Math.min(560, naturalHeight))}px`);
    });
  };
  const observer = new MutationObserver(syncResponseHeight);
  scope.onClose(() => observer.disconnect());
  observer.observe(result, { childList: true, subtree: true, characterData: true });
  article.addEventListener("toggle", syncResponseHeight);

  let binding: RSocketBinding | undefined;
  let invocation = 0;
  let activeStreamInvocation: number | undefined;
  button.addEventListener("click", async () => {
    if (activeStreamInvocation !== undefined) {
      invocation += 1;
      activeStreamInvocation = undefined;
      scope.release(binding);
      binding = undefined;
      setInvokeButtonState(button);
      status.textContent = "Cancelled";
      return;
    }

    const current = ++invocation;
    const streaming = operation.interaction === "requestStream";
    let callBinding: RSocketBinding | undefined;
    button.disabled = !streaming;
    if (streaming) {
      activeStreamInvocation = current;
      setInvokeButtonState(button, true);
    }
    result.className = "result muted";
    result.textContent = "Connecting…";
    status.textContent = "Running";
    try {
      const request = readRequest();
      const scheme = location.protocol === "https:" ? "wss:" : "ws:";
      const baseUrl = `${scheme}//${location.host}`;
      callBinding = await scope.acquire(RSocketBinding.connect({ url: RSocketBinding.serviceUrl(baseUrl, service.address) }));
      if (current !== invocation || scope.closed) return;
      binding = callBinding;
      const started = performance.now();
      if (operation.interaction === "fireAndForget") {
        if (operation.parameterName) await callBinding.fireAndForget(operation.route, request);
        else await callBinding.fireAndForget(operation.route);
        result.textContent = "Request accepted (fire-and-forget).";
      } else if (operation.interaction === "requestResponse") {
        const value = operation.parameterName
          ? await callBinding.requestResponse(operation.route, request)
          : await callBinding.requestResponse(operation.route);
        renderResponseValue(result, value);
      } else {
        result.replaceChildren();
        result.className = "result";
        let count = 0;
        const stream = operation.parameterName
          ? callBinding.requestStream(operation.route, request)
          : callBinding.requestStream(operation.route);
        for await (const value of stream) {
          if (scope.closed || current !== invocation) break;
          appendStreamEvent(result, count, value);
          count += 1;
          status.textContent = `${count} event${count === 1 ? "" : "s"}`;
        }
        if (!scope.closed && current === invocation && count === 0) result.textContent = "Stream completed without values.";
      }
      if (!scope.closed && current === invocation) {
        result.className = "result";
        status.textContent = `${status.textContent === "Running" ? "Complete" : status.textContent} · ${Math.round(performance.now() - started)} ms`;
      }
    } catch (error) {
      if (!scope.closed && current === invocation) {
        result.className = "result error";
        result.textContent = messageOf(error);
        status.textContent = "Failed";
      }
    } finally {
      scope.release(callBinding);
      if (binding === callBinding) binding = undefined;
      if (!scope.closed && current === invocation) {
        activeStreamInvocation = undefined;
        button.disabled = false;
        setInvokeButtonState(button);
      }
    }
  });
  return article;
}

function setInvokeButtonState(button: HTMLButtonElement, streaming = false): void {
  button.classList.toggle("cancel-stream", streaming);
  if (streaming) {
    button.textContent = "Cancel stream";
    return;
  }
  const arrow = document.createElement("span");
  arrow.textContent = "→";
  button.replaceChildren(document.createTextNode("Invoke "), arrow);
}

function renderResponseValue(container: HTMLElement, value: unknown): void {
  const body = document.createElement("pre");
  body.className = "response-value";
  renderHighlightedJson(body, value);
  container.replaceChildren(body);
}

function appendStreamEvent(container: HTMLElement, index: number, value: unknown): void {
  const row = document.createElement("div");
  row.className = "stream-event";
  const marker = document.createElement("span");
  marker.className = "stream-index";
  marker.textContent = `[${index}]`;
  const body = document.createElement("pre");
  body.className = "response-value";
  renderHighlightedJson(body, value);
  row.append(marker, body);
  container.append(row);
}

function renderHighlightedJson(container: HTMLElement, value: unknown): void {
  renderHighlightedJsonSource(container, pretty(value));
}

function renderHighlightedJsonSource(container: HTMLElement, source: string): void {
  const tokens = /("(?:\\.|[^"\\])*")(\s*:)?|\b(true|false|null)\b|-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?/g;
  let cursor = 0;
  for (const match of source.matchAll(tokens)) {
    const index = match.index;
    container.append(document.createTextNode(source.slice(cursor, index)));
    const quoted = match[1];
    const separator = match[2];
    const token = quoted ?? match[0];
    const span = document.createElement("span");
    span.className = quoted
      ? separator ? "json-key" : "json-string"
      : token === "null" ? "json-null"
      : token === "true" || token === "false" ? "json-boolean"
      : "json-number";
    span.textContent = token;
    container.append(span);
    if (separator) container.append(document.createTextNode(separator));
    cursor = index + match[0].length;
  }
  container.append(document.createTextNode(source.slice(cursor)));
}

function interactionLabel(interaction: OperationDescription["interaction"]): string {
  return interaction === "requestStream" ? "stream" : interaction === "fireAndForget" ? "send" : "request";
}

function messageOf(error: unknown): string { return error instanceof Error ? error.message : String(error); }
function escapeHtml(value: string): string {
  return value.replace(/[&<>"']/g, (character) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[character]!);
}
