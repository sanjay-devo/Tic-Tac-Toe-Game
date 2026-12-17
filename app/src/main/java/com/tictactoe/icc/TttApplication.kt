package com.tictactoe.icc

import android.app.Application
import com.google.firebase.database.FirebaseDatabase

class TttApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebaseDatabase.getInstance().setPersistenceEnabled(true)
    }
}