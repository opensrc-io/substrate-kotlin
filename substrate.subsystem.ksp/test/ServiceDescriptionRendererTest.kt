package substrate.subsystem.ksp

import substrate.rpc.schema.ksp.Interaction
import substrate.rpc.schema.ksp.OperationModel
import substrate.rpc.schema.ksp.PropertyModel
import substrate.rpc.schema.ksp.ServiceKind
import substrate.rpc.schema.ksp.ServiceModel
import substrate.rpc.schema.ksp.TypeDeclaration
import substrate.rpc.schema.ksp.TypeRef
import kotlin.test.Test
import kotlin.test.assertContains

class ServiceDescriptionRendererTest {
    @Test
    fun `renders the canonical compiler schema into runtime service metadata`() {
        val schema = ServiceModel(
            name = "CatalogService",
            address = "example.CatalogService",
            kind = ServiceKind.SERVICE,
            operations = listOf(
                OperationModel(
                    name = "find",
                    route = "find(example.Criteria)",
                    parameterName = "criteria",
                    request = TypeRef.Named("example.Criteria"),
                    response = TypeRef.RecordType(TypeRef.StringType),
                    interaction = Interaction.REQUEST_RESPONSE,
                ),
            ),
            declarations = listOf(
                TypeDeclaration.ObjectType(
                    qualifiedName = "example.Criteria",
                    typeParameters = emptyList(),
                    properties = listOf(
                        PropertyModel("query", TypeRef.Nullable(TypeRef.StringType), optional = true),
                    ),
                ),
            ),
        )

        val source = ServiceDescriptionRenderer().render(schema)

        assertContains(source, "address = \"example.CatalogService\"")
        assertContains(source, "request = TypeReference.Named(\"example.Criteria\", listOf())")
        assertContains(source, "response = TypeReference.RecordType(TypeReference.StringType)")
        assertContains(source, "PropertyDescription(name = \"query\", type = TypeReference.Nullable(TypeReference.StringType), optional = true)")
    }
}
