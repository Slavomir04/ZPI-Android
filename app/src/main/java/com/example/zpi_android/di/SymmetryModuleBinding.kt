package com.example.zpi_android.di

import com.example.zpi_android.domain.module.symmetry.ISymmetryModuleFactory
import com.example.zpi_android.domain.module.symmetry.TestSymmetryModule
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Który moduł symetrii jest używany w treningu.
 * Domyślnie testowy (wyniki oznaczone „TEST”); zmiana algorytmu wymaga podmiany tylko tej funkcji.
 */
@Module
@InstallIn(SingletonComponent::class)
class SymmetryModuleBinding {

    /** Fabryka modułu symetrii używanego w treningu – domyślnie [TestSymmetryModule]. */
    @Provides
    fun provideSymmetryModuleFactory(): ISymmetryModuleFactory = ISymmetryModuleFactory { assignment -> TestSymmetryModule(assignment) }
}
