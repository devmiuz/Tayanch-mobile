package uz.tayanch.app.data.security

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import android.system.Os
import androidx.annotation.StringRes
import java.io.File
import uz.tayanch.app.R

/** How this copy of the app came to be. */
enum class AppCopy(@StringRes val text: Int) {
    PROFILE(R.string.copy_blocked_profile),
    HOST(R.string.copy_blocked_host),
    RENAMED(R.string.copy_blocked_renamed),
}

/**
 * Pillar 25 — one phone, one app. A second copy gives its user a second account to
 * practise the questions with, and the server would take it for another phone: every
 * profile and every renamed app gets its own ANDROID_ID (see [DeviceInfo]).
 *
 * A doubt never blocks: when something cannot be read, the app is taken for the original.
 */
object CopyDetector {

    private const val PACKAGE = "uz.tayanch.app"

    /** User ids that phone makers give to their app twins: Samsung, Xiaomi and OnePlus. */
    private val TWIN_USERS = setOf(95, 999)

    fun find(context: Context): AppCopy? = when {
        context.packageName != PACKAGE -> AppCopy.RENAMED
        inProfile(context) -> AppCopy.PROFILE
        inHost(context) -> AppCopy.HOST
        else -> null
    }

    /**
     * Secure Folder, Dual Messenger, Dual Apps, Island, a work profile and Android's private
     * space are all profiles beside the main user. Another person's own user account on a
     * shared tablet is not a profile and stays allowed.
     */
    private fun inProfile(context: Context): Boolean {
        val userId = Process.myUid() / 100_000
        if (userId == 0) return false
        if (userId in TWIN_USERS) return true
        val users = context.getSystemService(UserManager::class.java) ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) users.isProfile
            else users.userProfiles.size > 1        // a profile also sees its main user
        }.getOrDefault(false)
    }

    /**
     * Parallel Space and the like do not install a copy: they run our code inside their own
     * process. The process, its Linux user and its files then belong to them, whatever the
     * answers they fake for [Context].
     */
    private fun inHost(context: Context): Boolean =
        foreignProcess() || foreignUid(context) || foreignFolder(context)

    private fun foreignProcess(): Boolean = check {
        val name = File("/proc/self/cmdline").readText().substringBefore('\u0000').trim()
        name.isNotEmpty() && name.substringBefore(':') != PACKAGE
    }

    private fun foreignUid(context: Context): Boolean = check {
        val owners = context.packageManager.getPackagesForUid(Process.myUid())
        !owners.isNullOrEmpty() && PACKAGE !in owners
    }

    /** The kernel tells where a file really is, even if its path was redirected. */
    private fun foreignFolder(context: Context): Boolean = check {
        val probe = File(context.filesDir, ".probe")
        val mode = ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE
        ParcelFileDescriptor.open(probe, mode).use { isForeign(Os.readlink("/proc/self/fd/${it.fd}")) }
    }

    /** "/data/user/0/com.host/virtual/uz.tayanch.app/..." belongs to com.host: the first package counts. */
    private fun isForeign(path: String): Boolean {
        if (DATA_FOLDERS.none(path::startsWith)) return false
        val owner = path.split('/').firstOrNull { '.' in it } ?: return false
        return owner != PACKAGE
    }

    private val DATA_FOLDERS = listOf("/data/data/", "/data/user/", "/data/user_de/", "/mnt/expand/")

    private inline fun check(test: () -> Boolean): Boolean = runCatching(test).getOrDefault(false)
}
