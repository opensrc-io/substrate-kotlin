export const styles = `
  :root { font-family: Inter, ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; color: #17211c; background: #f4f6f2; }
  * { box-sizing: border-box; }
  body { margin: 0; min-width: 320px; }
  button, input, select, textarea { font: inherit; }
  button { cursor: pointer; }
  .shell { min-height: 100vh; }
  .topbar { height: 68px; display: flex; align-items: center; justify-content: space-between; gap: 16px; padding: 0 32px; background: #14261d; color: white; }
  .brand { display: flex; align-items: center; gap: 13px; flex-shrink: 0; font-weight: 720; letter-spacing: -.02em; }
  .mark { padding: 8px; border: 1px solid #8cc09d; color: #bde6c9; font-size: 12px; font-family: ui-monospace, monospace; }
  .host-name { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; color: #b9c8bf; font-size: 13px; }
  main { width: min(1320px, calc(100% - 40px)); margin: 0 auto; padding: 54px 0 80px; }
  .eyebrow { color: #568164; font: 700 11px/1.2 ui-monospace, monospace; letter-spacing: .14em; text-transform: uppercase; }
  h1 { margin: 9px 0 12px; font-size: clamp(34px, 5vw, 58px); line-height: .98; letter-spacing: -.055em; font-weight: 650; }
  .lede { max-width: 660px; margin: 0; color: #5f6c64; font-size: 17px; line-height: 1.55; }
  .architecture { display: grid; grid-template-columns: minmax(0, 1fr) 230px; grid-template-areas: "clients clients" "business utilities" "access utilities" "resources resources"; margin-top: 46px; border: 1px solid #cfd5d0; background: #fff; box-shadow: 0 10px 34px rgba(23, 41, 31, .04); }
  .architecture-layer { display: grid; grid-template-columns: 150px minmax(0, 1fr); min-height: 176px; }
  .client-layer { grid-area: clients; min-height: 138px; border-bottom: 1px dashed #89928c; }
  .business-layer { grid-area: business; border-bottom: 1px dashed #89928c; }
  .access-layer { grid-area: access; }
  .resources-layer { grid-area: resources; min-height: 166px; border-top: 1px dashed #89928c; }
  .unclassified-layer { grid-column: 1 / -1; border-top: 1px dashed #89928c; }
  .layer-label { display: flex; align-items: center; padding: 28px 26px; font-size: 17px; font-weight: 760; line-height: 1.12; letter-spacing: -.02em; }
  .layer-content { display: grid; align-content: center; gap: 18px; padding: 28px 32px; min-width: 0; }
  .service-row { display: flex; flex-wrap: wrap; gap: 16px; }
  .layer-placeholder { justify-self: center; align-self: center; color: #929b94; font-size: 15px; text-align: center; }
  .utilities-layer { grid-area: utilities; display: flex; flex-direction: column; min-width: 0; padding: 26px 22px; border-left: 1px dashed #89928c; }
  .utilities-label { margin-bottom: 22px; font-size: 17px; font-weight: 760; letter-spacing: -.02em; text-align: center; }
  .utilities-content { display: grid; place-items: center; gap: 14px; flex: 1; }
  .service-card { position: relative; display: grid; place-items: center; width: 218px; min-height: 104px; padding: 16px; color: #1c211e; text-decoration: none; border: 1px solid #353a37; border-radius: 6px; box-shadow: 0 2px 0 rgba(23, 41, 31, .09); transition: transform .16s ease, box-shadow .16s ease, filter .16s ease; }
  .service-card.manager { background: #ffdc73; }
  .service-card.engine { background: #ff9635; }
  .service-card.access { background: #e3e4e3; }
  .service-card.utility { width: 100%; min-width: 0; min-height: 52px; padding: 10px 72px 10px 12px; background: #dec6e8; }
  .service-card.utility .service-operation-count { display: none; }
  .service-card.unclassified { background: #dec6e8; }
  .service-card:hover, .service-card:focus-visible { transform: translateY(-3px); box-shadow: 0 7px 18px rgba(23, 41, 31, .16); filter: saturate(1.05); outline: none; }
  .service-card.transition-source { view-transition-name: service-surface; }
  .stereotype { color: #6d7a72; font: 11px ui-monospace, monospace; }
  .service-status { position: absolute; top: 8px; right: 8px; display: inline-flex; align-items: center; gap: 4px; padding: 3px 5px; border: 1px solid rgba(53, 58, 55, .24); border-radius: 999px; background: rgba(255, 255, 255, .72); color: #6b776f; font-size: 8px; font-weight: 750; letter-spacing: .02em; }
  .service-status::before { content: ""; width: 5px; height: 5px; border-radius: 50%; background: currentColor; }
  .service-status.ready { color: #2d7040; }
  .service-status.starting { color: #8a6613; }
  .service-status.unavailable { color: #a04735; }
  .service-card h2 { margin: 0; font-size: 17px; line-height: 1.08; letter-spacing: -.025em; text-align: center; }
  .service-operation-count { position: absolute; top: calc(50% + 24px); left: 12px; right: 12px; color: rgba(28, 33, 30, .6); font-size: 10px; line-height: 1; text-align: center; }
  .address { overflow-wrap: anywhere; color: #718078; font: 12px/1.5 ui-monospace, monospace; }
  .empty { margin-top: 42px; padding: 28px; background: #fff; border: 1px solid #d6ddd7; color: #68766d; }
  .back { display: inline-flex; gap: 8px; align-items: center; color: #426d4d; text-decoration: none; font-size: 13px; font-weight: 700; }
  .service-page.manager { --service-accent: #d5a619; --service-tint: #fff1b8; }
  .service-page.engine { --service-accent: #e97014; --service-tint: #ffe0bf; }
  .service-page.access { --service-accent: #858b87; --service-tint: #eceeed; }
  .service-page.utility { --service-accent: #9b68aa; --service-tint: #f0e2f4; }
  .service-page.unclassified { --service-accent: #9b68aa; --service-tint: #f0e2f4; }
  .service-surface { overflow: hidden; margin-top: 30px; border: 1px solid #4c524e; border-top: 7px solid var(--service-accent); border-radius: 9px; background: var(--service-tint); view-transition-name: service-surface; }
  .service-head { display: flex; justify-content: space-between; align-items: end; gap: 24px; padding: 30px 32px; }
  .service-head h1 { font-size: clamp(34px, 4vw, 52px); }
  .service-meta { max-width: 420px; text-align: right; }
  .service-meta .address { display: block; margin-top: 6px; }
  .implementation-controls { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 18px 32px; border-top: 1px solid #aeb9b1; }
  .implementation-controls[hidden] { display: none; }
  .implementation-controls select, .implementation-controls button { padding: 7px 10px; border: 1px solid #899b8e; border-radius: 4px; background: #fff; }
  .implementation-status { color: #526159; font-size: 13px; }
  .service-contract { padding: 0 32px 32px; border-top: 1px solid color-mix(in srgb, var(--service-accent) 40%, transparent); background: color-mix(in srgb, var(--service-tint) 88%, #59635d); }
  .service-logs { padding: 29px 32px 32px; border-top: 1px solid #35443b; background: #111914; color: #dce7df; }
  .logs-intro { display: flex; align-items: end; justify-content: space-between; gap: 24px; }
  .logs-intro h2 { margin: 7px 0 0; font-size: 25px; letter-spacing: -.035em; }
  .logs-intro .eyebrow { color: #78a887; }
  .logs-controls { display: flex; align-items: center; gap: 12px; }
  .logs-status { display: inline-flex; align-items: center; gap: 6px; color: #9aada0; font: 11px ui-monospace, monospace; }
  .logs-status::before { content: ""; width: 6px; height: 6px; border-radius: 50%; background: #87958c; }
  .logs-status.live::before { background: #68ce83; box-shadow: 0 0 0 3px rgba(104, 206, 131, .12); }
  .logs-status.reconnecting::before { background: #d4a849; }
  .logs-refresh { border: 1px solid #526158; padding: 7px 10px; background: #1d2921; color: #dce7df; font-size: 11px; }
  .logs-refresh:hover { border-color: #799083; background: #26352b; }
  .log-stream { max-height: 430px; min-height: 118px; overflow: auto; margin-top: 18px; border: 1px solid #334038; background: #0b110d; font: 11px/1.55 ui-monospace, SFMono-Regular, Consolas, monospace; }
  .log-empty { display: grid; min-height: 116px; place-items: center; padding: 24px; color: #708078; text-align: center; }
  .log-entry { display: grid; grid-template-columns: 92px 58px minmax(150px, 220px) minmax(0, 1fr); gap: 11px; align-items: baseline; padding: 8px 12px; border-bottom: 1px solid #1b261f; }
  .log-entry:last-child { border-bottom: 0; }
  .log-time { color: #718079; }
  .log-severity { font-weight: 750; text-transform: uppercase; }
  .log-severity.verbose, .log-severity.debug { color: #81928a; }
  .log-severity.info { color: #76c98d; }
  .log-severity.warn { color: #e2b95c; }
  .log-severity.error, .log-severity.assert { color: #ec7e68; }
  .log-tag { overflow: hidden; color: #89a997; text-overflow: ellipsis; white-space: nowrap; }
  .log-message { min-width: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
  .log-throwable { grid-column: 4; margin: 4px 0 2px; color: #e39a8d; white-space: pre-wrap; overflow-wrap: anywhere; }
  .operations-intro { display: flex; align-items: end; justify-content: space-between; gap: 24px; padding-top: 27px; }
  .operations-intro h2 { margin: 7px 0 0; font-size: 25px; letter-spacing: -.035em; }
  .operations-intro p { margin: 0; color: #727e76; font-size: 13px; }
  .operations { display: grid; gap: 10px; margin-top: 17px; }
  .operations .empty { margin-top: 0; }
  .operation { overflow: hidden; background: #fff; border: 1px solid #cfd7d1; }
  .operation[open] { border-color: #aeb9b1; box-shadow: 0 8px 24px rgba(23, 41, 31, .06); }
  .operation-head { display: flex; align-items: center; gap: 13px; padding: 17px 20px; cursor: pointer; list-style: none; user-select: none; }
  .operation-head::-webkit-details-marker { display: none; }
  .operation[open] > .operation-head { border-bottom: 1px solid #e2e7e3; }
  .operation-head:hover { background: #fafbf9; }
  .operation-head:focus-visible { outline: 3px solid color-mix(in srgb, var(--service-accent) 28%, transparent); outline-offset: -3px; }
  .operation-signature { min-width: 0; overflow-wrap: anywhere; }
  .operation-name { font-size: 17px; font-weight: 720; letter-spacing: -.02em; }
  .signature-punctuation { color: #7a877f; font-size: 14px; }
  .signature-type { color: #53665a; font: 12px ui-monospace, monospace; }
  .interaction-label { flex: 0 0 auto; margin-left: auto; padding: 4px 7px; border: 1px solid color-mix(in srgb, var(--service-accent) 42%, transparent); border-radius: 999px; background: var(--service-tint); color: #59665e; font: 700 9px ui-monospace, monospace; letter-spacing: .07em; text-transform: uppercase; }
  .operation-body { display: grid; grid-template-columns: minmax(0, 1fr) minmax(320px, .85fr); min-height: var(--response-height, 250px); }
  .request, .response { min-width: 0; min-height: 0; padding: 24px; }
  .response { position: relative; display: flex; flex-direction: column; overflow: hidden; contain: size; padding-bottom: 0; border-left: 1px solid #d2dbd4; background: #eef2ef; color: #33483a; }
  .response::after { content: ""; position: absolute; z-index: 2; right: 0; bottom: 0; left: 0; height: 10px; pointer-events: none; box-shadow: inset 0 -9px 9px -9px rgb(48 65 53 / 32%); }
  .panel-title { display: flex; justify-content: space-between; margin-bottom: 18px; color: #6b786f; font: 700 10px ui-monospace, monospace; letter-spacing: .12em; text-transform: uppercase; }
  .response .panel-title { flex: 0 0 auto; color: #697a6e; }
  .type-label { letter-spacing: 0; text-transform: none; font-weight: 500; }
  .json-editor { min-height: 145px; margin-bottom: 18px; padding: 13px 15px; overflow: auto; border: 1px solid #d2ddd5; border-left: 3px solid #8da996; background: #f0f5f1; color: #526159; white-space: pre; font: 12px/1.75 ui-monospace, monospace; }
  .json-editor:focus-within { border-color: #91aa98; border-left-color: #4e7c5a; background: #edf4ef; }
  .json-composite { display: inline-block; min-width: 0; vertical-align: top; }
  .json-indent { display: block; padding-left: 19px; }
  .json-property { display: grid; grid-template-columns: auto minmax(0, 1fr); min-width: 0; }
  .json-array-item { display: flex; align-items: flex-start; min-width: 0; }
  .json-property-key { flex: 0 0 auto; color: #326b91; }
  .json-property-value { min-width: 0; }
  .json-token-input, .json-enum-select { min-width: 2ch; max-width: 34ch; margin: 0; border: 0; border-bottom: 1px dotted transparent; outline: 0; background: transparent; font: inherit; }
  .json-token-input:hover, .json-token-input:focus, .json-enum-select:hover, .json-enum-select:focus { border-bottom-color: currentColor; }
  .json-token-input.string { color: #9a542f; }
  .json-token-input.number { color: #7250a0; }
  .json-enum-select { width: auto; padding: 0 15px 0 0; color: #9a542f; cursor: pointer; }
  .json-boolean-select { padding-right: 15px; color: #18766c; }
  .json-null-button { margin: 0; border: 0; border-bottom: 1px dotted #8b5970; padding: 0; background: transparent; color: #8b5970; font: inherit; cursor: pointer; }
  .json-null-active { display: inline-flex; align-items: flex-start; gap: 6px; }
  .json-null-checkbox { width: 11px; height: 11px; margin: 5px 0 0; accent-color: #8b5970; cursor: pointer; }
  .json-array-item { gap: 7px; }
  .json-array-item > .json-property-value { flex: 0 1 auto; }
  .json-array-action { margin: 0; border: 0; padding: 0 3px; background: transparent; color: #829087; font: 11px/1.75 ui-monospace, monospace; cursor: pointer; }
  .json-array-action:hover, .json-array-action:focus-visible { color: #426d4d; outline: none; }
  .json-raw-input { display: block; width: min(100%, 48ch); min-height: 70px; border: 0; border-left: 1px solid #cbd6ce; padding: 5px 9px; outline: 0; resize: vertical; background: rgba(255, 255, 255, .42); color: #33483a; font: inherit; }
  .invoke { display: inline-flex; align-items: center; gap: 9px; border: 0; padding: 11px 17px; background: #29633a; color: #fff; font-weight: 750; font-size: 13px; }
  .invoke:hover { background: #1d502d; }
  .invoke.cancel-stream { background: #a04735; }
  .invoke.cancel-stream:hover { background: #843728; }
  .invoke:disabled { cursor: wait; opacity: .6; }
  .invoke-controls { display: flex; align-items: center; gap: 11px; }
  .result { flex: 1 1 145px; min-height: 0; overflow: auto; overscroll-behavior: contain; white-space: pre-wrap; overflow-wrap: anywhere; color: #33483a; font: 12px/1.65 ui-monospace, monospace; }
  .result.muted { color: #718077; }
  .result.error { color: #a04432; }
  .response-value { min-width: 0; margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; color: inherit; font: inherit; }
  .json-key { color: #326b91; }
  .json-string { color: #9a542f; }
  .json-number { color: #7250a0; }
  .json-boolean { color: #18766c; }
  .json-null { color: #8b5970; }
  .stream-event { display: grid; grid-template-columns: 48px minmax(0, 1fr); gap: 12px; align-items: start; }
  .stream-event + .stream-event { margin-top: 16px; padding-top: 16px; border-top: 1px solid #d5ddd7; }
  .stream-index { align-self: stretch; padding-right: 10px; border-right: 1px solid #c8d3cb; color: #829087; text-align: right; user-select: none; }
  .status { color: #718278; font-size: 11px; text-transform: none; letter-spacing: 0; }
  ::view-transition-group(service-surface) { animation-duration: 460ms; animation-timing-function: cubic-bezier(.22, 1, .36, 1); }
  ::view-transition-old(root) { animation: 150ms ease-out both fade-away; }
  ::view-transition-new(root) { animation: 280ms 100ms ease-out both fade-in; }
  @keyframes fade-away { to { opacity: 0; } }
  @keyframes fade-in { from { opacity: 0; } }
  @media (prefers-reduced-motion: reduce) { ::view-transition-group(*), ::view-transition-old(root), ::view-transition-new(root) { animation-duration: .001ms; animation-delay: 0ms; } }
  @media (max-width: 760px) { .topbar { padding: 0 20px; } main { width: min(100% - 28px, 1320px); padding-top: 36px; } .architecture { display: block; } .architecture-layer { display: block; } .client-layer, .business-layer, .access-layer, .resources-layer, .unclassified-layer { border-top: 0; border-bottom: 1px dashed #89928c; } .layer-label { padding: 17px 20px; border-right: 0; border-bottom: 1px dashed #89928c; } .layer-content { padding: 20px; } .utilities-layer { padding: 20px; border-left: 0; border-bottom: 1px dashed #89928c; } .utilities-label { text-align: left; } .service-card { width: 100%; } .service-head { display: block; padding: 24px 22px; } .service-contract { padding: 0 22px 24px; } .service-meta { margin-top: 18px; text-align: left; } .operations-intro { display: block; padding-top: 22px; } .operations-intro p { margin-top: 9px; } .operation-body { grid-template-columns: 1fr; } .response { border-top: 1px solid #d2dbd4; border-left: 0; } .service-logs { padding: 24px 22px; } .logs-intro { display: block; } .logs-controls { margin-top: 14px; justify-content: space-between; } .log-entry { grid-template-columns: 82px 54px minmax(0, 1fr); } .log-message, .log-throwable { grid-column: 1 / -1; } }
`;
