package io.github.ericfl1998.hypermodes.sdk;

import io.github.ericfl1998.hypermodes.sdk.ActionRequest;
import io.github.ericfl1998.hypermodes.sdk.ActionReceipt;
import io.github.ericfl1998.hypermodes.sdk.IActionCallback;

interface IActionService {
    int getProtocolVersion();
    void execute(in ActionRequest request, IActionCallback callback);
}
