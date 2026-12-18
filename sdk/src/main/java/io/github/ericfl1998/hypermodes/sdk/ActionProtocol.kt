package io.github.ericfl1998.hypermodes.sdk

/**
 * Wire-level constants for discovering and talking to third-party action providers.
 */
object ActionProtocol {
    const val HYPERMODES_PACKAGE = "io.github.ericfl1998.hypermodes"
    const val ACTION_PROVIDER = "io.github.ericfl1998.hypermodes.sdk.ACTION_PROVIDER"
    const val ACTION_CATALOG = "io.github.ericfl1998.hypermodes.sdk.ACTION_CATALOG"
    const val PERMISSION_EXECUTE = "io.github.ericfl1998.hypermodes.permission.EXECUTE_SDK_ACTION"

    const val SCHEMA_VERSION = 1
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_TIMEOUT_MS = 10_000L
}

object ReceiptStatus {
    const val SUCCESS = "SUCCESS"
    const val INVALID_ARGUMENT = "INVALID_ARGUMENT"
    const val UNSUPPORTED_ACTION = "UNSUPPORTED_ACTION"
    const val USER_ACTION_REQUIRED = "USER_ACTION_REQUIRED"
    const val FAILED = "FAILED"
}
