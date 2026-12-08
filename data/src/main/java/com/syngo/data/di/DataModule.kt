package com.syngo.data.di

import com.syngo.data.repository.BindingRepositoryImpl
import com.syngo.data.repository.PreferencesRepositoryImpl
import com.syngo.data.repository.TotpRepositoryImpl
import com.syngo.domain.repository.BindingRepository
import com.syngo.domain.repository.PreferencesRepository
import com.syngo.domain.repository.TotpRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {

    @Binds
    @Singleton
    abstract fun bindTotpRepository(impl: TotpRepositoryImpl): TotpRepository

    @Binds
    @Singleton
    abstract fun bindBindingRepository(impl: BindingRepositoryImpl): BindingRepository

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(impl: PreferencesRepositoryImpl): PreferencesRepository
}
