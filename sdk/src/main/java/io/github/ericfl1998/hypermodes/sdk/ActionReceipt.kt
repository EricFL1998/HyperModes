package io.github.ericfl1998.hypermodes.sdk

import android.os.Parcel
import android.os.Parcelable

/**
 * The single final receipt a provider returns for an [ActionRequest].
 */
class ActionReceipt(
    val requestId: String,
    val status: String,
    val fieldId: String? = null,
    val message: String? = null
) : Parcelable {

    private constructor(source: Parcel) : this(
        requestId = source.readString().orEmpty(),
        status = source.readString().orEmpty(),
        fieldId = source.readString(),
        message = source.readString()
    )

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(requestId)
        dest.writeString(status)
        dest.writeString(fieldId)
        dest.writeString(message)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<ActionReceipt> {
        override fun createFromParcel(source: Parcel): ActionReceipt = ActionReceipt(source)
        override fun newArray(size: Int): Array<ActionReceipt?> = arrayOfNulls(size)
    }
}
