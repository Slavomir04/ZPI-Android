package com.example.zpi_android.domain.module.modules.phase.impl.hmm

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal interface PhaseClassifier : AutoCloseable {
    val config: HmmModelConfig
    fun predict(features: DoubleArray): DoubleArray
}

internal class OnnxPhaseClassifier(model: ByteArray) : PhaseClassifier {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(1)
        options.setInterOpNumThreads(1)
        environment.createSession(model, options)
    }
    override val config: HmmModelConfig
    private val tensor: OnnxTensor
    private val buffer: java.nio.FloatBuffer

    init {
        try {
            val metadata = requireNotNull(session.metadata.customMetadata["phase_detector"]) {
                "ONNX model is missing phase_detector metadata; use export_onnx.py"
            }
            config = Json.decodeFromString<HmmModelConfig>(metadata).also { it.validate() }
            val input = session.inputInfo[config.inputName]?.info as? TensorInfo
            require(input?.type == OnnxJavaType.FLOAT && input.shape.size == 2 &&
                input.shape[1] == config.featureNames.size.toLong()) { "Invalid ONNX input" }
            val output = session.outputInfo[config.probabilitiesOutputName]?.info as? TensorInfo
            require(output?.type == OnnxJavaType.FLOAT && output.shape.size == 2 &&
                output.shape[1] == config.classes.size.toLong()) { "Invalid ONNX output" }
            buffer = ByteBuffer.allocateDirect(config.featureNames.size * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder()).asFloatBuffer()
            tensor = OnnxTensor.createTensor(environment, buffer, longArrayOf(1, config.featureNames.size.toLong()))
        } catch (exception: Exception) {
            session.close()
            throw exception
        }
    }

    override fun predict(features: DoubleArray): DoubleArray {
        require(features.size == config.featureNames.size && features.all { it.isFinite() })
        buffer.clear()
        for (value in features) buffer.put(value.toFloat())
        buffer.rewind()
        return session.run(mapOf(config.inputName to tensor)).use { result ->
            val output = result.get(config.probabilitiesOutputName).orElseThrow().value as Array<*>
            val probabilities = output.single() as FloatArray
            require(probabilities.size == config.classes.size)
            DoubleArray(4).also { posterior ->
                for ((index, state) in config.classes.withIndex()) posterior[state] = probabilities[index].toDouble()
            }
        }
    }

    override fun close() {
        try {
            tensor.close()
        } finally {
            session.close()
        }
    }
}
