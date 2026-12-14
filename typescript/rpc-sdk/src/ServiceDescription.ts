import type { SubstrateInteraction } from "./SubstrateBinding";

export interface SubstrateServiceCatalog {
  readonly name: string;
  readonly services: readonly SubstrateServiceDescription[];
  readonly listeners: readonly SubstrateProtocolListenerDescription[];
  readonly implementations?: readonly SubstrateServiceImplementationDescription[];
}

export interface SubstrateServiceImplementationDescription {
  readonly serviceInterface: string;
  readonly tag: string;
  readonly active: boolean;
}

export interface SubstrateProtocolListenerDescription {
  readonly protocolId: string;
  readonly listenerId?: string;
  readonly host: string;
  readonly port: number;
}

export interface SubstrateServiceDescription {
  readonly name: string;
  readonly address: string;
  readonly kind: "service" | "utility";
  readonly operations: readonly SubstrateOperationDescription[];
  readonly types: readonly SubstrateTypeDescription[];
}

export interface SubstrateOperationDescription {
  readonly name: string;
  readonly route: string;
  readonly parameterName: string | null;
  readonly request: SubstrateTypeReference;
  readonly response: SubstrateTypeReference;
  readonly interaction: SubstrateInteraction;
}

export type SubstrateTypeReference =
  | { readonly type: "string" }
  | { readonly type: "number" }
  | { readonly type: "boolean" }
  | { readonly type: "void" }
  | { readonly type: "parameter"; readonly name: string }
  | { readonly type: "named"; readonly name: string; readonly arguments: readonly SubstrateTypeReference[] }
  | { readonly type: "array"; readonly element: SubstrateTypeReference }
  | { readonly type: "record"; readonly value: SubstrateTypeReference }
  | { readonly type: "nullable"; readonly value: SubstrateTypeReference };

export type SubstrateTypeDescription =
  | {
      readonly type: "object";
      readonly name: string;
      readonly typeParameters: readonly string[];
      readonly properties: readonly SubstratePropertyDescription[];
    }
  | {
      readonly type: "stringUnion";
      readonly name: string;
      readonly typeParameters: readonly string[];
      readonly values: readonly string[];
    }
  | {
      readonly type: "sealedUnion";
      readonly name: string;
      readonly typeParameters: readonly string[];
      readonly discriminator: string;
      readonly variants: readonly SubstrateUnionVariantDescription[];
    }
  | {
      readonly type: "alias";
      readonly name: string;
      readonly typeParameters: readonly string[];
      readonly target: SubstrateTypeReference;
    };

export interface SubstratePropertyDescription {
  readonly name: string;
  readonly type: SubstrateTypeReference;
  readonly optional: boolean;
}

export interface SubstrateUnionVariantDescription {
  readonly serialName: string;
  readonly type: Extract<SubstrateTypeReference, { readonly type: "named" }>;
}
