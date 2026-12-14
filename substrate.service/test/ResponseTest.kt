package substrate.service

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

class ResponseTest {
    @Test
    fun `getOrElse supports returning a failure from the calling function`() {
        val failure = Response.Failure(listOf(ExampleError.NotFound))

        assertSame(failure, increment(failure))
        assertEquals(Response.Success(2), increment(Response.Success(1)))
    }

    @Test
    fun `map transforms success and preserves failure`() {
        val failure = Response.Failure(listOf(ExampleError.NotFound))
        var transformations = 0

        val success: Response<String> = Response.Success(2).map { value: Int ->
            transformations++
            value.toString()
        }
        val failed: Response<String> = failure.map { value: Int ->
            transformations++
            value.toString()
        }

        assertEquals(Response.Success("2"), success)
        assertSame(failure, failed)
        assertEquals(1, transformations)
    }

    @Test
    fun `andThen chains success and preserves failure`() {
        val failure = Response.Failure(listOf(ExampleError.NotFound))
        var operations = 0

        val success: Response<String> = Response.Success(2).andThen { value: Int ->
            operations++
            Response.Success(value.toString())
        }
        val failed: Response<String> = failure.andThen { value: Int ->
            operations++
            Response.Success(value.toString())
        }

        assertEquals(Response.Success("2"), success)
        assertSame(failure, failed)
        assertEquals(1, operations)
    }

    @Test
    fun `mapEach transforms values inside a successful list`() {
        val response: Response<List<Int>> = Response.Success(listOf(1, 2, 3))

        val transformed: Response<List<String>> = response.mapEach { value: Int -> value.toString() }

        assertEquals(Response.Success(listOf("1", "2", "3")), transformed)
    }

    @Test
    fun `andThenEach stops at the first failure`() {
        val failure = Response.Failure(listOf(ExampleError.NotFound))
        val visited = mutableListOf<Int>()
        val response: Response<List<Int>> = Response.Success(listOf(1, 2, 3))

        val transformed: Response<List<String>> = response.andThenEach { value: Int ->
            visited.add(value)
            if (value == 2) failure else Response.Success(value.toString())
        }

        assertSame(failure, transformed)
        assertEquals(listOf(1, 2), visited)
    }

    @Test
    fun `success uses the public Substrate response discriminator`() {
        val response: Response<String> = Response.Success("ok")
        val encoded = Json.encodeToString(response)

        assertEquals("""{"type":"substrate.service.Response.Success","value":"ok"}""", encoded)
        assertEquals(response, Json.decodeFromString<Response<String>>(encoded))
    }

    @Test
    fun `serializes service-specific errors by their public fields`() {
        val encoded = Json.encodeToString<Response<String>>(Response(ExampleError.NotFound))

        assertEquals(
            """{"type":"substrate.service.Response.Failure","errors":[{"code":"NotFound","message":"The requested value was not found."}]}""",
            encoded,
        )

        val decoded = assertIs<Response.Failure>(Json.decodeFromString<Response<String>>(encoded))
        assertEquals("NotFound", decoded.errors.single().code)
        assertEquals("The requested value was not found.", decoded.errors.single().message)
    }

    private fun increment(response: Response<Int>): Response<Int> {
        val value = response.getOrElse { return this }
        return Response.Success(value + 1)
    }

    @Serializable
    private enum class ExampleError(override val message: String) : ErrorCode {
        NotFound("The requested value was not found.");

        override val code: String = name
    }
}
