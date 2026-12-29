package com.johnsontech.kanbantasker.feature.lists

import javax.inject.Inject

class ListFeatureRepositories
    @Inject
    constructor(
        val paging: ListPagingRepositories,
        val conversions: ListConversionRepositories,
    )
