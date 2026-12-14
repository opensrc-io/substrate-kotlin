package substrate.rpc.schema.ksp

import kotlin.test.Test
import kotlin.test.assertEquals

class ServiceMethodValidationTest {
    @Test
    fun `reports stable diagnostics for invalid rpc method shapes`() {
        val diagnostics = validateServiceMethods(
            listOf(
                validMethod("valid"),
                validMethod("tooManyArguments").copy(parameterCount = 2),
                validMethod("generic").copy(hasTypeParameters = true),
                validMethod("blocking").copy(isSuspending = false),
                validMethod("suspendingStream").copy(returnsFlow = true),
                validMethod("invalidNotification").copy(returnsUnit = false, isFireAndForget = true),
                validMethod("lookup"),
                validMethod("lookup"),
            ),
        )

        assertEquals(
            listOf(
                "Substrate service method tooManyArguments must be a suspend unary/Unit method or a non-suspending Flow method, with at most one parameter and no type parameters.",
                "Substrate service method generic must be a suspend unary/Unit method or a non-suspending Flow method, with at most one parameter and no type parameters.",
                "Substrate service method blocking must be a suspend unary/Unit method or a non-suspending Flow method, with at most one parameter and no type parameters.",
                "Substrate service method suspendingStream must be a suspend unary/Unit method or a non-suspending Flow method, with at most one parameter and no type parameters.",
                "@FireAndForget may only be used on suspending Substrate service methods returning Unit.",
                "Substrate service method overloads are not supported: lookup. Use distinct operation names.",
            ),
            diagnostics.map(ServiceMethodDiagnostic::message),
        )
    }

    private fun validMethod(name: String) = ServiceMethodShape(
        name = name,
        parameterCount = 1,
        hasTypeParameters = false,
        isSuspending = true,
        returnsFlow = false,
        returnsUnit = true,
        isFireAndForget = false,
    )
}
