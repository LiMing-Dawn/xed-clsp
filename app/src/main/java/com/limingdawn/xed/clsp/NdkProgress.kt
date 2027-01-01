package com.limingdawn.xed.clsp

/** Localized UI progress plus stable English diagnostic text for installer logs. */
internal data class NdkProgress(val resource: Int, val diagnostic: String, val args: List<Any> = emptyList())
