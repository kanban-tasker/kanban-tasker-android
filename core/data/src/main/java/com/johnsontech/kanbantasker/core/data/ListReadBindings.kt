package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.domain.ListConversionRepository
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class ListReadBindings {
    @Binds
    abstract fun conversions(implementation: DefaultListConversionRepository): ListConversionRepository

    @Binds
    abstract fun lists(implementation: DefaultListReadRepository): ListReadRepository

    @Binds
    abstract fun positions(implementation: DefaultListItemPositionRepository): ListItemPositionRepository

    @Binds
    abstract fun writes(implementation: DefaultListWriteRepository): ListWriteRepository

    @Binds
    abstract fun tags(implementation: DefaultListTagReadRepository): ListTagReadRepository
}
