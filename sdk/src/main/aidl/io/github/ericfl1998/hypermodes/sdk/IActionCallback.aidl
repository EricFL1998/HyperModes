package io.github.ericfl1998.hypermodes.sdk;

import io.github.ericfl1998.hypermodes.sdk.ActionReceipt;

oneway interface IActionCallback {
    void onResult(in ActionReceipt receipt);
}
