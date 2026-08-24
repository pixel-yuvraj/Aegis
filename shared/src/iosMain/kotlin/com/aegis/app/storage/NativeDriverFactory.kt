package com.aegis.app.storage

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import com.aegis.app.storage.db.AegisDatabase

/**
 * The iOS driver: plain SQLite, with **no** whole-file encryption.
 *
 * This is decision D3's cost, in one class. There is no first-party SQLCipher for Kotlin/Native, so on
 * iOS the only protection is the per-column AEAD in [EncryptedTextColumn]. Content is still encrypted;
 * structure is not. An attacker with a device image learns how many conversations exist, how many
 * messages each holds, in which direction and at what times — and nothing about what any of them say.
 * iOS local storage is therefore measurably weaker than Android's, and the phase 6 threat model has to
 * say so plainly rather than describe both platforms as "encrypted at rest".
 *
 * [sqlCipherKey] is ignored, which is the whole point of the paragraph above.
 *
 * ## What is still owed here (phase 4)
 *
 * - **File location and backup exclusion.** This uses SQLiter's default directory. It has not been
 *   established what that is on iOS, whether it is covered by iCloud/iTunes backup, or whether
 *   `NSURLIsExcludedFromBackupKey` needs setting — the Android side deliberately puts the file in
 *   `noBackupFilesDir` and iOS has no equivalent decision recorded yet. A backed-up copy would leak
 *   exactly the structural metadata described above.
 * - **Data protection class.** `NSFileProtectionCompleteUntilFirstUserAuthentication` or stronger
 *   would give iOS something in the direction of Android's `setUnlockedDeviceRequired`. Not set.
 * - **`PRAGMA secure_delete`.** Set per connection on Android; not set here.
 *
 * None of this is guesswork that can be resolved from a Windows host, so it is written down as owed
 * rather than filled in with a plausible-looking answer. Until phase 4, treat this class as compiling
 * and untested: no iOS device or simulator has ever opened this database.
 */
class NativeDriverFactory(
    private val databaseName: String = DriverFactory.DATABASE_NAME,
) : DriverFactory {

    override fun open(sqlCipherKey: ByteArray): SqlDriver =
        NativeSqliteDriver(AegisDatabase.Schema, databaseName)
}
