@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.akash.pocketmind.inferencellamacpp

import com.akash.pocketmind.inferenceapi.ChatMessage
import com.akash.pocketmind.inferenceapi.LoadConfig
import com.akash.pocketmind.inferenceapi.Role
import com.akash.pocketmind.llama.LLAMA_DEFAULT_SEED
import com.akash.pocketmind.llama.LLAMA_LOAD_MODE_MMAP
import com.akash.pocketmind.llama.LLAMA_PROCESS_TYPE_DECODE
import com.akash.pocketmind.llama.llama_backend_init
import cnames.structs.llama_batch_ext
import com.akash.pocketmind.llama.llama_batch_ext_add_token
import com.akash.pocketmind.llama.llama_batch_ext_clear
import com.akash.pocketmind.llama.llama_batch_ext_free
import com.akash.pocketmind.llama.llama_batch_ext_init
import com.akash.pocketmind.llama.llama_batch_ext_set_output_logits
import com.akash.pocketmind.llama.llama_batch_ext_set_pos
import com.akash.pocketmind.llama.llama_chat_apply_template
import com.akash.pocketmind.llama.llama_chat_message
import cnames.structs.llama_context
import com.akash.pocketmind.llama.llama_context_default_params
import com.akash.pocketmind.llama.llama_free
import com.akash.pocketmind.llama.llama_get_embeddings_ith
import com.akash.pocketmind.llama.llama_get_embeddings_seq
import com.akash.pocketmind.llama.llama_get_memory
import com.akash.pocketmind.llama.llama_init_from_model
import com.akash.pocketmind.llama.llama_memory_clear
import cnames.structs.llama_model
import com.akash.pocketmind.llama.llama_model_chat_template
import com.akash.pocketmind.llama.llama_model_default_params
import com.akash.pocketmind.llama.llama_model_free
import com.akash.pocketmind.llama.llama_model_get_vocab
import com.akash.pocketmind.llama.llama_model_load_from_file
import com.akash.pocketmind.llama.llama_model_n_embd
import com.akash.pocketmind.llama.llama_n_ctx
import com.akash.pocketmind.llama.llama_posVar
import com.akash.pocketmind.llama.llama_process
import com.akash.pocketmind.llama.llama_sampler
import com.akash.pocketmind.llama.llama_sampler_chain_add
import com.akash.pocketmind.llama.llama_sampler_chain_default_params
import com.akash.pocketmind.llama.llama_sampler_chain_init
import com.akash.pocketmind.llama.llama_sampler_free
import com.akash.pocketmind.llama.llama_sampler_init_dist
import com.akash.pocketmind.llama.llama_sampler_init_greedy
import com.akash.pocketmind.llama.llama_sampler_init_penalties
import com.akash.pocketmind.llama.llama_sampler_init_top_k
import com.akash.pocketmind.llama.llama_sampler_init_temp
import com.akash.pocketmind.llama.llama_sampler_init_top_p
import com.akash.pocketmind.llama.llama_sampler_sample
import com.akash.pocketmind.llama.llama_token_to_piece
import com.akash.pocketmind.llama.llama_tokenVar
import com.akash.pocketmind.llama.llama_tokenize
import cnames.structs.llama_vocab
import com.akash.pocketmind.llama.llama_vocab_is_eog
import com.akash.pocketmind.llama.llama_vocab_n_tokens
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.copy
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread

/**
 * [LlamaBackend] for iOS: Kotlin calls llama.h directly through cinterop, so there is no C++
 * glue file and no JNI (design §5.3). Same contract as `pocketmind_jni.cpp`: handles, codes,
 * last error; never throws for bad input. `gpuLayers` > 0 offloads to Metal on a real iPhone.
 *
 * Not compiled yet: cinterop needs the full Xcode app (plan T7). Written against llama.h at b13013.
 */
class IosLlamaBackend : LlamaBackend {

    private class Session(
        val model: CPointer<llama_model>,
        val ctx: CPointer<llama_context>,
        val vocab: CPointer<llama_vocab>,
        val batch: CPointer<llama_batch_ext>,
        val batchCapacity: Int,
    ) {
        var sampler: CPointer<llama_sampler>? = null
    }

    private val sessions = HashMap<Long, Session>()
    private var nextHandle = 1L
    private var lastError = ""

    private fun session(handle: Long): Session? = sessions[handle] ?: run { lastError = "invalid handle"; null }

    override fun load(path: String, config: LoadConfig, embeddings: Boolean): Long {
        initBackend
        if (!hasGgufMagic(path)) return 0
        val modelParams = llama_model_default_params().copy {
            n_gpu_layers = config.gpuLayers
            load_mode = LLAMA_LOAD_MODE_MMAP
        }
        val model = llama_model_load_from_file(path, modelParams)
            ?: run { lastError = "failed to load model (corrupt file or not enough memory)"; return 0 }
        val ctxParams = llama_context_default_params().copy {
            n_ctx = config.contextSize.toUInt()
            n_batch = config.batchSize.toUInt()
            n_ubatch = config.batchSize.toUInt()
            n_threads = config.threads
            n_threads_batch = config.threads
            this.embeddings = embeddings
            no_perf = true
        }
        val ctx = llama_init_from_model(model, ctxParams)
            ?: run { llama_model_free(model); lastError = "failed to create context (not enough memory?)"; return 0 }
        val batch = llama_batch_ext_init(ctx)
            ?: run { llama_free(ctx); llama_model_free(model); lastError = "failed to allocate batch"; return 0 }
        val vocab = llama_model_get_vocab(model)!!
        val handle = nextHandle++
        sessions[handle] = Session(model, ctx, vocab, batch, config.batchSize)
        return handle
    }

    override fun free(handle: Long) {
        val s = sessions.remove(handle) ?: return
        s.sampler?.let { llama_sampler_free(it) }
        llama_batch_ext_free(s.batch)
        llama_free(s.ctx)
        llama_model_free(s.model)
    }

    override fun tokenize(handle: Long, text: String, addSpecial: Boolean): IntArray? {
        val s = session(handle) ?: return null
        val bytes = text.encodeToByteArray()
        if (bytes.isEmpty()) return IntArray(0)
        return bytes.usePinned { pinned ->
            val ptr = pinned.addressOf(0)
            var needed = -llama_tokenize(s.vocab, ptr, bytes.size, null, 0, addSpecial, true)
            if (needed < 0) needed = -needed
            memScoped {
                val out = allocArray<llama_tokenVar>(needed + 1)
                val count = llama_tokenize(s.vocab, ptr, bytes.size, out, needed + 1, addSpecial, true)
                if (count < 0) { lastError = "tokenize failed"; null } else IntArray(count) { out[it] }
            }
        }
    }

    override fun applyChatTemplate(handle: Long, messages: List<ChatMessage>): String? {
        val s = session(handle) ?: return null
        val template = llama_model_chat_template(s.model, null) ?: run { lastError = "model has no chat template"; return null }
        return memScoped {
            val msgs = allocArray<llama_chat_message>(messages.size)
            messages.forEachIndexed { i, m ->
                msgs[i].role = when (m.role) { Role.System -> "system"; Role.User -> "user"; Role.Assistant -> "assistant" }.cstr.ptr
                msgs[i].content = m.content.cstr.ptr
            }
            var cap = 4096
            var buf = allocArray<ByteVar>(cap)
            var len = llama_chat_apply_template(template, msgs, messages.size.toULong(), true, buf, cap)
            if (len > cap) {
                cap = len
                buf = allocArray(cap)
                len = llama_chat_apply_template(template, msgs, messages.size.toULong(), true, buf, cap)
            }
            if (len < 0) { lastError = "chat template not supported"; null } else buf.readBytes(len).decodeToString()
        }
    }

    override fun decode(handle: Long, tokens: IntArray, startPos: Int, wantOutput: Boolean): Int {
        val s = session(handle) ?: return -100
        if (tokens.isEmpty()) { lastError = "empty batch"; return -101 }
        if (tokens.size > s.batchCapacity) { lastError = "batch larger than batch size"; return -102 }
        if (startPos + tokens.size > llama_n_ctx(s.ctx).toInt()) { lastError = "context full"; return LlamaBackend.DECODE_CONTEXT_FULL }
        llama_batch_ext_clear(s.batch)
        memScoped {
            val pos = alloc<llama_posVar>()
            tokens.forEachIndexed { i, token ->
                val idx = llama_batch_ext_add_token(s.batch, 0, token)
                if (idx < 0) { lastError = "invalid token in batch"; return -103 }
                pos.value = startPos + i
                llama_batch_ext_set_pos(s.batch, idx, pos.ptr)
                llama_batch_ext_set_output_logits(s.batch, idx, wantOutput && i == tokens.lastIndex)
            }
        }
        val rc = llama_process(s.ctx, LLAMA_PROCESS_TYPE_DECODE, s.batch)
        if (rc != 0) lastError = "llama_process returned $rc"
        return rc
    }

    override fun setSampler(handle: Long, temperature: Float, topP: Float, seed: Int?) {
        val s = session(handle) ?: return
        s.sampler?.let { llama_sampler_free(it) }
        val chain = llama_sampler_chain_init(llama_sampler_chain_default_params())
        if (temperature <= 0f) {
            llama_sampler_chain_add(chain, llama_sampler_init_greedy())
        } else {
            // Small models loop without these: penalise the last 128 tokens, keep the 40 likeliest.
            llama_sampler_chain_add(chain, llama_sampler_init_penalties(llama_vocab_n_tokens(s.vocab), 128, 1.15f, 0f, 0f))
            llama_sampler_chain_add(chain, llama_sampler_init_top_k(40))
            llama_sampler_chain_add(chain, llama_sampler_init_top_p(topP, 1u))
            llama_sampler_chain_add(chain, llama_sampler_init_temp(temperature))
            llama_sampler_chain_add(chain, llama_sampler_init_dist(seed?.toUInt() ?: LLAMA_DEFAULT_SEED.toUInt()))
        }
        s.sampler = chain
    }

    override fun sample(handle: Long): Int {
        val s = session(handle) ?: return -1
        val sampler = s.sampler ?: run { lastError = "sampler not set"; return -1 }
        return llama_sampler_sample(sampler, s.ctx, -1)
    }

    override fun isEndOfGeneration(handle: Long, token: Int): Boolean =
        session(handle)?.let { llama_vocab_is_eog(it.vocab, token) } ?: false

    override fun tokenPiece(handle: Long, token: Int): ByteArray {
        val s = session(handle) ?: return ByteArray(0)
        return memScoped {
            var cap = 256
            var buf = allocArray<ByteVar>(cap)
            var n = llama_token_to_piece(s.vocab, token, buf, cap, 0, false)
            if (n < 0) {
                cap = -n
                buf = allocArray(cap)
                n = llama_token_to_piece(s.vocab, token, buf, cap, 0, false)
            }
            if (n <= 0) ByteArray(0) else buf.readBytes(n)
        }
    }

    override fun clearKv(handle: Long) {
        session(handle)?.let { llama_memory_clear(llama_get_memory(it.ctx), true) }
    }

    override fun contextSize(handle: Long): Int = session(handle)?.let { llama_n_ctx(it.ctx).toInt() } ?: 0

    override fun embeddingSize(handle: Long): Int = session(handle)?.let { llama_model_n_embd(it.model) } ?: 0

    override fun embedding(handle: Long): FloatArray? {
        val s = session(handle) ?: return null
        val n = llama_model_n_embd(s.model)
        val v = llama_get_embeddings_seq(s.ctx, 0) ?: llama_get_embeddings_ith(s.ctx, -1)
            ?: run { lastError = "no embeddings (is this an embedding model?)"; return null }
        return FloatArray(n) { v[it] }
    }

    override fun lastError(): String = lastError

    private fun hasGgufMagic(path: String): Boolean {
        val file = fopen(path, "rb") ?: run { lastError = "model file not found or not readable: $path"; return false }
        val magic = ByteArray(4)
        val read = magic.usePinned { fread(it.addressOf(0), 1u, 4u, file) }
        fclose(file)
        if (read.toInt() != 4 || magic.decodeToString() != "GGUF") { lastError = "not a GGUF file"; return false }
        return true
    }

    private companion object {
        val initBackend: Unit by lazy { llama_backend_init() }
    }
}
