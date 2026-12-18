package io.github.ericfl1998.hypermodes.sdk

/**
 * A validated parameter value of one of the three v1 public parameter types.
 */
sealed interface ParamValue {
    data class BooleanValue(val value: Boolean) : ParamValue
    data class IntegerValue(val value: Int) : ParamValue
    data class StringValue(val value: String) : ParamValue

    fun toBundleValue(): Any = when (this) {
        is BooleanValue -> value
        is IntegerValue -> value
        is StringValue -> value
    }
}

fun ParamValue.toLong(): Long = when (this) {
    is ParamValue.BooleanValue -> if (value) 1L else 0L
    is ParamValue.IntegerValue -> value.toLong()
    is ParamValue.StringValue -> throw IllegalArgumentException("String parameter is not numeric")
}

fun ParamValue.asBoolean(): Boolean? = (this as? ParamValue.BooleanValue)?.value
fun ParamValue.asInt(): Int? = (this as? ParamValue.IntegerValue)?.value
fun ParamValue.asString(): String? = (this as? ParamValue.StringValue)?.value
