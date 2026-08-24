package com.aegis.app.crypto

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * `slots.bin` in the app's private data directory.
 *
 * ## Where the caller should put it
 *
 * `Context.noBackupFilesDir`, not `filesDir`. The app manifest sets `allowBackup="false"`, so
 * today nothing leaves the device either way; `noBackupFilesDir` means a later manifest change
 * cannot quietly start shipping the wrapped key to Google's or the user's cloud backup. The blob
 * is useless off-device — its outer layer is under a non-exportable hardware key that no backup
 * can carry — so this is defence in depth rather than the thing standing between the file and an
 * attacker. It also matters for the kill switch: a backup copy of `slots.bin` that outlived the
 * wipe would still be undecryptable, but it would prove an account had existed.
 *
 * ## Why the write is this careful
 *
 * This file holds the only wrapped copy of the database key. A torn write — process killed
 * mid-write, or the page cache lost to a battery pull — would leave a partial file and an account
 * nobody can open, including the legitimate user. So a write goes to a temporary file, is flushed
 * to the storage device with `fd.sync()`, and is then moved into place. `Files.move` with
 * `ATOMIC_MOVE` maps to `rename(2)`, which either replaces the target completely or not at all.
 *
 * What this does **not** guarantee: the directory entry created by the rename is atomic with
 * respect to readers, but its durability across a power loss would need an `fsync` on the
 * directory, and there is no way to do that from Java — a directory cannot be opened as a stream.
 * The consequence is bounded and safe. A crash in that window leaves the *previous* file intact,
 * so the previous password still works; it cannot produce a state where neither password works,
 * because the new file is fully durable before the rename begins.
 */
internal class FileSlotVaultStorage(directoryPath: String) : SlotVaultStorage {

    private val directory = File(directoryPath)
    private val file = File(directory, FILE_NAME)
    private val temp = File(directory, "$FILE_NAME.tmp")

    override fun read(): ByteArray? =
        try {
            if (file.isFile) file.readBytes() else null
        } catch (_: IOException) {
            null
        }

    override fun write(bytes: ByteArray) {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("cannot create ${directory.path}")
        }
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        Files.move(
            temp.toPath(),
            file.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
    }

    override fun delete() {
        // Overwriting before unlinking is deliberately not attempted. On flash it does not erase
        // anything — the controller writes the zeros to a different physical block and leaves the
        // original readable — so it would buy nothing but the appearance of a guarantee. The
        // guarantee comes from destroying the Keystore alias, which makes any surviving copy of
        // this file undecryptable.
        file.delete()
        temp.delete()
    }

    private companion object {
        const val FILE_NAME = "slots.bin"
    }
}

actual fun fileSlotVaultStorage(directoryPath: String): SlotVaultStorage =
    FileSlotVaultStorage(directoryPath)
