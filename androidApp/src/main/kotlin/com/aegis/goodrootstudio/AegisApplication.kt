package com.aegis.goodrootstudio

import android.app.Application
import com.aegis.app.di.AndroidPlatformBindings
import com.aegis.app.di.AppGraph

/**
 * Owns the one [AppGraph] for the process (decision D6).
 *
 * `Application` rather than a static initialiser or a companion `lateinit`, because the graph needs a
 * `Context` and must outlive every Activity: an unlocked session has to survive rotation, and a graph
 * rebuilt per Activity would close the database on every configuration change.
 *
 * Nothing here unlocks anything. Construction touches no key material and performs no I/O — the
 * primitives inside the graph are `lazy`, so the Keystore, `slots.bin` and the database are all
 * untouched until a login path asks for them. Startup cost stays at zero and, more importantly, a
 * cold start does not read the vault before the user has typed anything.
 */
class AegisApplication : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(AndroidPlatformBindings(this))
    }
}
