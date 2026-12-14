import type { TypeDescription, TypeReference, UnionVariantDescription } from "./generated/IActuator";

interface JsonInput { readonly element: HTMLElement; readonly read: () => unknown }
export interface SchemaContext { readonly definitions: ReadonlyMap<string, TypeDescription>; readonly parameters: ReadonlyMap<string, TypeReference> }
interface JsonObjectMembers { readonly element: HTMLElement; readonly count: number; readonly read: () => Record<string, unknown> }
interface ResolvedObject { readonly definition: Extract<TypeDescription, { type: "object" }>; readonly context: SchemaContext }

export function createJsonInput(reference: TypeReference, context: SchemaContext, label: string): JsonInput {
  const wrapper = document.createElement("div");
  wrapper.className = "json-editor";
  const control = createJsonControl(reference, context, label);
  wrapper.append(control.element);
  return { element: wrapper, read: control.read };
}

function createJsonControl(
  reference: TypeReference,
  context: SchemaContext,
  label: string,
  ancestors: ReadonlySet<string> = new Set(),
): JsonInput {
  if (reference.type === "nullable") return createNullableJsonControl(reference.value, context, label, ancestors);
  if (reference.type === "parameter") {
    return createJsonControl(context.parameters.get(reference.name) ?? { type: "string" }, context, label, ancestors);
  }
  if (reference.type === "string") return createStringJsonControl(label);
  if (reference.type === "number") return createNumberJsonControl(label);
  if (reference.type === "boolean") return createBooleanJsonControl(label);
  if (reference.type === "void") return staticJsonControl("null", undefined, "json-null");
  if (reference.type === "array") return createArrayJsonControl(reference.element, context, label, ancestors);
  if (reference.type === "record") {
    return createRawJsonControl(pretty(exampleValue(reference, context)), label);
  }

  const definition = context.definitions.get(reference.name);
  if (!definition) return createRawJsonControl("{}", label);
  const identity = referenceIdentity(reference);
  if (ancestors.has(identity)) return createRawJsonControl("{}", label);
  const nestedAncestors = new Set(ancestors).add(identity);
  const parameters = new Map(context.parameters);
  definition.typeParameters?.forEach((name, index) => parameters.set(name, reference.arguments?.[index] ?? { type: "string" }));
  const nested: SchemaContext = { definitions: context.definitions, parameters };
  if (definition.type === "alias") return createJsonControl(definition.target, nested, label, nestedAncestors);
  if (definition.type === "stringUnion") return createEnumJsonControl(definition.values, label);
  if (definition.type === "sealedUnion") return createUnionJsonControl(definition, nested, label, nestedAncestors);
  return createObjectJsonControl(definition, nested, nestedAncestors);
}

function createStringJsonControl(label: string): JsonInput {
  const wrapper = document.createElement("span");
  wrapper.className = "json-string";
  const input = document.createElement("input");
  input.className = "json-token-input string";
  input.type = "text";
  input.value = "string";
  input.setAttribute("aria-label", label);
  const resize = () => { input.style.width = `${Math.max(2, Math.min(34, input.value.length + 1))}ch`; };
  input.addEventListener("input", resize);
  resize();
  wrapper.append(document.createTextNode('"'), input, document.createTextNode('"'));
  return { element: wrapper, read: () => input.value };
}

function createNumberJsonControl(label: string): JsonInput {
  const input = document.createElement("input");
  input.className = "json-token-input number";
  input.type = "text";
  input.inputMode = "decimal";
  input.value = "0";
  input.setAttribute("aria-label", label);
  input.style.width = "4ch";
  return {
    element: input,
    read: () => {
      const value = Number(input.value);
      if (!Number.isFinite(value)) throw new Error(`${label} must be a number`);
      return value;
    },
  };
}

function createBooleanJsonControl(label: string): JsonInput {
  const select = document.createElement("select");
  select.className = "json-enum-select json-boolean-select";
  select.setAttribute("aria-label", label);
  select.append(new Option("true", "true"), new Option("false", "false"));
  return { element: select, read: () => select.value === "true" };
}

function createEnumJsonControl(values: readonly string[], label: string): JsonInput {
  const wrapper = document.createElement("span");
  wrapper.className = "json-string";
  const select = document.createElement("select");
  select.className = "json-enum-select";
  select.setAttribute("aria-label", label);
  for (const value of values) select.append(new Option(value, value));
  wrapper.append(document.createTextNode('"'), select, document.createTextNode('"'));
  return { element: wrapper, read: () => select.value };
}

function createNullableJsonControl(
  reference: TypeReference,
  context: SchemaContext,
  label: string,
  ancestors: ReadonlySet<string>,
): JsonInput {
  const wrapper = document.createElement("span");
  let isNull = true;
  let active: JsonInput | undefined;
  const renderNull = () => {
    isNull = true;
    const button = document.createElement("button");
    button.type = "button";
    button.className = "json-null-button";
    button.textContent = "null";
    button.title = `Set ${label}`;
    button.addEventListener("click", () => {
      isNull = false;
      active = createJsonControl(reference, context, label, ancestors);
      const state = document.createElement("span");
      state.className = "json-null-active";
      const checkbox = document.createElement("input");
      checkbox.type = "checkbox";
      checkbox.className = "json-null-checkbox";
      checkbox.setAttribute("aria-label", `Set ${label} to null`);
      checkbox.title = "Set to null";
      checkbox.addEventListener("change", () => { if (checkbox.checked) renderNull(); });
      state.append(checkbox, active.element);
      wrapper.replaceChildren(state);
      active.element.querySelector<HTMLElement>("input, select, textarea, button")?.focus();
    });
    wrapper.replaceChildren(button);
  };
  renderNull();
  return { element: wrapper, read: () => isNull ? null : active?.read() };
}

function createObjectJsonControl(
  definition: Extract<TypeDescription, { type: "object" }>,
  context: SchemaContext,
  ancestors: ReadonlySet<string>,
): JsonInput {
  const wrapper = document.createElement("span");
  wrapper.className = "json-composite";
  const members = createObjectMembers(definition, context, ancestors);
  wrapper.append(document.createTextNode("{"), members.element, document.createTextNode("}"));
  return { element: wrapper, read: members.read };
}

function createObjectMembers(
  definition: Extract<TypeDescription, { type: "object" }>,
  context: SchemaContext,
  ancestors: ReadonlySet<string>,
): JsonObjectMembers {
  const container = document.createElement("span");
  container.className = "json-indent";
  const controls = definition.properties.map((property) => [
    property.name,
    createJsonControl(property.type, context, property.name, ancestors),
  ] as const);
  controls.forEach(([name, control], index) => {
    const row = document.createElement("span");
    row.className = "json-property";
    const key = document.createElement("span");
    key.className = "json-property-key";
    key.textContent = `${JSON.stringify(name)}: `;
    const value = document.createElement("span");
    value.className = "json-property-value";
    value.append(control.element, document.createTextNode(index < controls.length - 1 ? "," : ""));
    row.append(key, value);
    container.append(row);
  });
  return {
    element: container,
    count: controls.length,
    read: () => Object.fromEntries(controls.map(([name, control]) => [name, control.read()])),
  };
}

function createArrayJsonControl(
  elementType: TypeReference,
  context: SchemaContext,
  label: string,
  ancestors: ReadonlySet<string>,
): JsonInput {
  const wrapper = document.createElement("span");
  wrapper.className = "json-composite";
  const rows = document.createElement("span");
  rows.className = "json-indent";
  const controls: JsonInput[] = [createJsonControl(elementType, context, `${label} item 0`, ancestors)];
  const refresh = () => {
    rows.replaceChildren();
    controls.forEach((control, index) => {
      const row = document.createElement("span");
      row.className = "json-array-item";
      const value = document.createElement("span");
      value.className = "json-property-value";
      value.append(control.element, document.createTextNode(index < controls.length - 1 ? "," : ""));
      const remove = document.createElement("button");
      remove.type = "button";
      remove.className = "json-array-action";
      remove.textContent = "×";
      remove.title = "Remove item";
      remove.addEventListener("click", () => { controls.splice(index, 1); refresh(); });
      row.append(value, remove);
      rows.append(row);
    });
    const add = document.createElement("button");
    add.type = "button";
    add.className = "json-array-action";
    add.textContent = "+ item";
    add.addEventListener("click", () => {
      controls.push(createJsonControl(elementType, context, `${label} item ${controls.length}`, ancestors));
      refresh();
    });
    const addRow = document.createElement("span");
    addRow.className = "json-array-item";
    addRow.append(add);
    rows.append(addRow);
  };
  refresh();
  wrapper.append(document.createTextNode("["), rows, document.createTextNode("]"));
  return { element: wrapper, read: () => controls.map((control) => control.read()) };
}

function createUnionJsonControl(
  definition: Extract<TypeDescription, { type: "sealedUnion" }>,
  context: SchemaContext,
  label: string,
  ancestors: ReadonlySet<string>,
): JsonInput {
  const wrapper = document.createElement("span");
  wrapper.className = "json-composite";
  const body = document.createElement("span");
  body.className = "json-indent";
  const discriminatorRow = document.createElement("span");
  discriminatorRow.className = "json-property";
  const key = document.createElement("span");
  key.className = "json-property-key";
  key.textContent = `${JSON.stringify(definition.discriminator)}: `;
  const discriminator = createEnumJsonControl(definition.variants.map((variant) => variant.serialName), `${label} variant`);
  const discriminatorValue = document.createElement("span");
  discriminatorValue.className = "json-property-value";
  discriminatorRow.append(key, discriminatorValue);
  const slot = document.createElement("span");
  let variantRead: () => Record<string, unknown> = () => ({});
  const refresh = () => {
    const selected = String(discriminator.read());
    const variant = definition.variants.find((candidate) => candidate.serialName === selected) ?? definition.variants[0];
    const resolved = variant && resolveObjectReference(unionVariantType(variant), context);
    if (resolved) {
      const variantAncestors = new Set(ancestors).add(referenceIdentity(unionVariantType(variant)));
      const members = createObjectMembers(resolved.definition, resolved.context, variantAncestors);
      members.element.style.paddingLeft = "0";
      variantRead = members.read;
      slot.replaceChildren(members.element);
      discriminatorValue.replaceChildren(discriminator.element, document.createTextNode(members.count > 0 ? "," : ""));
    } else {
      variantRead = () => ({});
      slot.replaceChildren();
      discriminatorValue.replaceChildren(discriminator.element);
    }
  };
  discriminator.element.querySelector("select")?.addEventListener("change", refresh);
  body.append(discriminatorRow, slot);
  wrapper.append(document.createTextNode("{"), body, document.createTextNode("}"));
  refresh();
  return {
    element: wrapper,
    read: () => ({ [definition.discriminator]: discriminator.read(), ...variantRead() }),
  };
}

function resolveObjectReference(reference: TypeReference, context: SchemaContext): ResolvedObject | undefined {
  if (reference.type === "parameter") {
    return resolveObjectReference(context.parameters.get(reference.name) ?? { type: "string" }, context);
  }
  if (reference.type === "nullable") return resolveObjectReference(reference.value, context);
  if (reference.type !== "named") return undefined;
  const definition = context.definitions.get(reference.name);
  if (!definition) return undefined;
  const parameters = new Map(context.parameters);
  definition.typeParameters?.forEach((name, index) => parameters.set(name, reference.arguments?.[index] ?? { type: "string" }));
  const nested: SchemaContext = { definitions: context.definitions, parameters };
  if (definition.type === "alias") return resolveObjectReference(definition.target, nested);
  if (definition.type !== "object") return undefined;
  return { definition, context: nested };
}

function unionVariantType(
  variant: UnionVariantDescription,
): Extract<TypeReference, { type: "named" }> {
  if (variant.type.type !== "named") throw new Error("Expected a named union variant");
  return variant.type;
}

function createRawJsonControl(initialValue: string, label: string): JsonInput {
  const input = document.createElement("textarea");
  input.className = "json-raw-input";
  input.spellcheck = false;
  input.value = initialValue;
  input.setAttribute("aria-label", label);
  return { element: input, read: () => parseJson(input.value, label) };
}

function staticJsonControl(text: string, value: unknown, className: string): JsonInput {
  const element = document.createElement("span");
  element.className = className;
  element.textContent = text;
  return { element, read: () => value };
}

function parseJson(value: string, label: string): unknown {
  try { return JSON.parse(value); }
  catch { throw new Error(`${label} must contain valid JSON`); }
}

export function typeLabel(reference: TypeReference): string {
  switch (reference.type) {
    case "named": return `${simpleName(reference.name)}${reference.arguments?.length ? `<${reference.arguments.map(typeLabel).join(", ")}>` : ""}`;
    case "array": return `${typeLabel(reference.element)}[]`;
    case "record": return `Record<string, ${typeLabel(reference.value)}>`;
    case "nullable": return `${typeLabel(reference.value)} | null`;
    case "parameter": return reference.name;
    default: return reference.type;
  }
}

function referenceIdentity(reference: Extract<TypeReference, { type: "named" }>): string {
  return `${reference.name}<${(reference.arguments ?? []).map(typeLabel).join(",")}>`;
}

export function exampleValue(
  reference: TypeReference,
  context: SchemaContext,
  ancestors: ReadonlySet<string> = new Set(),
): unknown {
  switch (reference.type) {
    case "string": return "string";
    case "number": return 0;
    case "boolean": return true;
    case "void": return undefined;
    case "nullable": return exampleValue(reference.value, context, ancestors);
    case "array": return [exampleValue(reference.element, context, ancestors)];
    case "record": return { key: exampleValue(reference.value, context, ancestors) };
    case "parameter": return exampleValue(context.parameters.get(reference.name) ?? { type: "string" }, context, ancestors);
    case "named": break;
  }

  const definition = context.definitions.get(reference.name);
  if (!definition) return {};
  const identity = referenceIdentity(reference);
  if (ancestors.has(identity)) return {};
  const nestedAncestors = new Set(ancestors).add(identity);
  const parameters = new Map(context.parameters);
  definition.typeParameters?.forEach((name, index) => parameters.set(name, reference.arguments?.[index] ?? { type: "string" }));
  const nested: SchemaContext = { definitions: context.definitions, parameters };

  if (definition.type === "alias") return exampleValue(definition.target, nested, nestedAncestors);
  if (definition.type === "stringUnion") return definition.values[0] ?? "value";
  if (definition.type === "sealedUnion") {
    const variant = definition.variants[0];
    if (!variant) return {};
    const value = exampleValue(unionVariantType(variant), nested, nestedAncestors);
    return {
      [definition.discriminator]: variant.serialName,
      ...(typeof value === "object" && value !== null && !Array.isArray(value) ? value : { value }),
    };
  }
  return Object.fromEntries(definition.properties.map((property) => [
    property.name,
    exampleValue(property.type, nested, nestedAncestors),
  ]));
}

function simpleName(value: string): string { return value.split(".").at(-1) ?? value; }
export function pretty(value: unknown): string { return value === undefined ? "void" : JSON.stringify(value, null, 2); }
