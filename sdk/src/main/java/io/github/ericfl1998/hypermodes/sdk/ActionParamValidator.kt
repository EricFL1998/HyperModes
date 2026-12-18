package io.github.ericfl1998.hypermodes.sdk

import android.os.Bundle

data class ParamValidationError(
    val fieldId: String,
    val code: Code,
    val message: String
) {
    enum class Code {
        MISSING_REQUIRED,
        NULL_VALUE,
        UNKNOWN_FIELD,
        TYPE_MISMATCH,
        INVALID_OPTION,
        OUT_OF_RANGE,
        STEP_MISMATCH
    }
}

data class ParamValidationResult(
    val valid: Boolean,
    val errors: List<ParamValidationError>,
    val normalized: Map<String, ParamValue>
) {
    fun errorFor(fieldId: String): ParamValidationError? = errors.firstOrNull { it.fieldId == fieldId }
    fun firstError(): ParamValidationError? = errors.firstOrNull()
}

/**
 * Shared validation used when saving, test-running, dispatching and receiving an action.
 * Input values may be raw platform values (Boolean/Int/String) or [ParamValue] instances.
 */
object ActionParamValidator {

    fun defaults(action: CatalogAction): Map<String, ParamValue> =
        action.params.mapNotNull { param -> param.defaultValue?.let { param.id to it } }.toMap()

    fun validate(action: CatalogAction, values: Map<String, Any?>): ParamValidationResult {
        val errors = mutableListOf<ParamValidationError>()
        val normalized = linkedMapOf<String, ParamValue>()
        val declared = action.params.associateBy { it.id }

        for (param in action.params) {
            if (!values.containsKey(param.id)) {
                if (param.required) {
                    errors += ParamValidationError(
                        param.id,
                        ParamValidationError.Code.MISSING_REQUIRED,
                        "Required parameter '${param.id}' is missing"
                    )
                }
                continue
            }
            val raw = values[param.id]
            if (raw == null) {
                errors += ParamValidationError(
                    param.id,
                    ParamValidationError.Code.NULL_VALUE,
                    "Parameter '${param.id}' must not be null"
                )
                continue
            }
            when (param.type) {
                ParamType.BOOLEAN -> {
                    val value = when (raw) {
                        is Boolean -> raw
                        is ParamValue.BooleanValue -> raw.value
                        else -> null
                    }
                    if (value == null) {
                        errors += typeMismatch(param, "boolean")
                    } else {
                        normalized[param.id] = ParamValue.BooleanValue(value)
                    }
                }
                ParamType.ENUM -> {
                    val value = when (raw) {
                        is String -> raw
                        is ParamValue.StringValue -> raw.value
                        else -> null
                    }
                    if (value == null) {
                        errors += typeMismatch(param, "string option id")
                    } else if (param.options.none { it.id == value }) {
                        errors += ParamValidationError(
                            param.id,
                            ParamValidationError.Code.INVALID_OPTION,
                            "Option '$value' is not declared for parameter '${param.id}'"
                        )
                    } else {
                        normalized[param.id] = ParamValue.StringValue(value)
                    }
                }
                ParamType.INTEGER -> {
                    val value = when (raw) {
                        is Int -> raw
                        is ParamValue.IntegerValue -> raw.value
                        else -> null
                    }
                    if (value == null) {
                        errors += typeMismatch(param, "32-bit integer")
                    } else {
                        val min = param.min ?: Int.MIN_VALUE
                        val max = param.max ?: Int.MAX_VALUE
                        if (value < min || value > max) {
                            errors += ParamValidationError(
                                param.id,
                                ParamValidationError.Code.OUT_OF_RANGE,
                                "Parameter '${param.id}' must be between $min and $max"
                            )
                        } else if ((value - min) % param.step != 0) {
                            errors += ParamValidationError(
                                param.id,
                                ParamValidationError.Code.STEP_MISMATCH,
                                "Parameter '${param.id}' must be aligned to step ${param.step} from $min"
                            )
                        } else {
                            normalized[param.id] = ParamValue.IntegerValue(value)
                        }
                    }
                }
            }
        }
        for (key in values.keys) {
            if (key !in declared) {
                errors += ParamValidationError(
                    key,
                    ParamValidationError.Code.UNKNOWN_FIELD,
                    "Parameter '$key' is not declared by action '${action.id}'"
                )
            }
        }
        return ParamValidationResult(errors.isEmpty(), errors, normalized)
    }

    fun validateBundle(action: CatalogAction, bundle: Bundle): ParamValidationResult {
        val values = mutableMapOf<String, Any?>()
        for (key in bundle.keySet()) {
            values[key] = bundle.get(key)
        }
        return validate(action, values)
    }

    private fun typeMismatch(param: ActionParam, expected: String) =
        ParamValidationError(
            param.id,
            ParamValidationError.Code.TYPE_MISMATCH,
            "Parameter '${param.id}' must be a $expected"
        )
}
