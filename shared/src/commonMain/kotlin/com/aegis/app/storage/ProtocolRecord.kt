package com.aegis.app.storage

import kotlin.jvm.JvmInline

/**
 * A serialized libsignal record, in **plaintext**, on its way to or from a sealed column.
 *
 * A wrapper rather than a bare `ByteArray` for two reasons, one mechanical and one about safety.
 *
 * The mechanical one: SQLDelight only asks for a [app.cash.sqldelight.ColumnAdapter] when a column's
 * declared Kotlin type differs from the default mapping of its SQL type. `BLOB` already maps to
 * `ByteArray`, so a column declared `BLOB AS kotlin.ByteArray` is the identity mapping and would get
 * **no adapter at all** — the record would be written to disk in the clear, and nothing in the build
 * would complain. Declaring the column as `BLOB AS ProtocolRecord` is what forces the encrypting
 * adapter to exist. That is a load-bearing detail, hence this comment.
 *
 * The safety one: it makes the two directions distinguishable in the type system. Inside the protocol
 * store, `ProtocolRecord` is always the decrypted value and `ByteArray` is always what the column
 * holds, so passing a sealed blob where a plaintext record is expected does not compile.
 *
 * Public only because SQLDelight's generated row classes are public and would otherwise expose an
 * internal type; the adapter that gives it meaning ([EncryptedBlobColumn]) is internal, and nothing
 * outside `storage/` and `protocol/` has a reason to construct one.
 *
 * The wrapped array is *not* copied and *not* wipeable through this type. Callers that hold key
 * material — which is every caller in `protocol/`, since these records contain private keys — are
 * responsible for wiping [bytes] once libsignal has parsed it. See [EncryptedBlobColumn] for why the
 * adapter cannot do it for them.
 */
@JvmInline
value class ProtocolRecord(val bytes: ByteArray)
