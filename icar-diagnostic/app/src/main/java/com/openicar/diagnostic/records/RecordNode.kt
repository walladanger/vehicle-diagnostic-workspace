package com.openicar.diagnostic.records

interface RecordNode {
    val name: String
    val uri: String
    val isDirectory: Boolean
    fun children(): List<RecordNode>
    fun find(name: String): RecordNode?
    fun readBytes(): ByteArray
    fun createDirectory(name: String): RecordNode
    fun writeFile(name: String, bytes: ByteArray)
}
