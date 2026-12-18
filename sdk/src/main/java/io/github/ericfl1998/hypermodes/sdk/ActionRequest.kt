package io.github.ericfl1998.hypermodes.sdk

import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable

/**
 * A single logical execution request handed to a third-party provider service.
 * [params] only contains the declared, typed public parameters of the action.
 */
class ActionRequest(
    val protocolVersion: Int,
    val requestId: String,
    val actionId: String,
    val contractVersion: Int,
    val params: Bundle,
    val deadlineElapsedRealtimeMs: Long
) : Parcelable {

    private constructor(source: Parcel) : this(
        protocolVersion = source.readInt(),
        requestId = source.readString().orEmpty(),
        actionId = source.readString().orEmpty(),
        contractVersion = source.readInt(),
        params = source.readBundle(ActionRequest::class.java.classLoader) ?: Bundle(),
        deadlineElapsedRealtimeMs = source.readLong()
    )

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(protocolVersion)
        dest.writeString(requestId)
        dest.writeString(actionId)
        dest.writeInt(contractVersion)
        dest.writeBundle(params)
        dest.writeLong(deadlineElapsedRealtimeMs)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<ActionRequest> {
        override fun createFromParcel(source: Parcel): ActionRequest = ActionRequest(source)
        override fun newArray(size: Int): Array<ActionRequest?> = arrayOfNulls(size)
    }
}
