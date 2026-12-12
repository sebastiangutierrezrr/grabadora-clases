package com.sebastian.grabadora.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sebastian.grabadora.App
import com.sebastian.grabadora.data.SchoolClass
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Gives the screens the timetable and lets them change it. */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val db = (application as App).db

    val classes: StateFlow<List<SchoolClass>> = db.classDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveClass(c: SchoolClass) = viewModelScope.launch { db.classDao().upsert(c) }

    fun deleteClass(c: SchoolClass) = viewModelScope.launch { db.classDao().delete(c) }
}
