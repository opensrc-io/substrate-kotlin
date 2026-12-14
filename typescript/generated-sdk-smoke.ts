import type { CompatibilitySdk } from "../build/tasks/_test.gateway_gatewayArtifacts@substrate.build.gateway/gateway/compatibility/v1/sdk";
import { JsonRpcSdk } from "@opensrc/substrate-rpc-sdk-jsonrpc";
import { RSocketSdk } from "@opensrc/substrate-rpc-sdk-rsocket";
import {
  type Bike,
  type Car,
  type FindByIdRequest,
  type IProductAccess,
  type ProductId,
  IProductAccessSdk,
} from "../build/generated/test.test-system/main/resources/ksp/access/product/contract/IProductAccess";

type Assert<T extends true> = T;
type IsExact<Left, Right> =
  (<Value>() => Value extends Left ? 1 : 2) extends
  (<Value>() => Value extends Right ? 1 : 2) ? true : false;

type ProductIdUsesItsSerializedWireType = Assert<IsExact<ProductId, string>>;
type OperationRequestPreservesDtoType = Assert<IsExact<IProductAccess.FindByIdRequest, FindByIdRequest>>;

const dependencyDtoShapes: [Bike, Car] = [
  { id: "bike-1", numGears: 12 },
  { id: "car-1", brand: "Volvo", color: "blue" },
];

async function chooseProtocol(): Promise<void> {
  const rsocket = await RSocketSdk.connect(IProductAccessSdk, "ws://localhost:7000");
  const jsonRpc = await JsonRpcSdk.connect(IProductAccessSdk, "http://localhost:7001");

  rsocket.close();
  jsonRpc.close();
}

void chooseProtocol;
void dependencyDtoShapes;
const productIdUsesItsSerializedWireType: ProductIdUsesItsSerializedWireType = true;
void productIdUsesItsSerializedWireType;
const operationRequestPreservesDtoType: OperationRequestPreservesDtoType = true;
void operationRequestPreservesDtoType;

async function checkGateway(sdk: CompatibilitySdk): Promise<void> {
  const products = sdk["product-search"];
  const result = await products["find-item"]({ id: "9007199254740993", label: null });
  if (result.type === "substrate.service.Response.Success") {
    const id: string = result.value.id;
    await products.ack(id);
  }
  for await (const item of products.watch()) {
    const tag: "stock" = item.type;
    void tag;
  }
}

void checkGateway;
