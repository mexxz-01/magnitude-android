package dev.magnitude.android.catalog

data class CatalogModel(
    val id: String,
    val name: String,
    val lab: String,
    val family: String,
    val totalParamsB: Double,
    val activeParamsB: Double,
    val quant: String,
    val sizeBytes: Long,
    val contextLength: Int,
    val isMoe: Boolean,
    val hfRepo: String,
    val ggufFilename: String,
    val description: String
) {
    val downloadUrl: String
        get() = "https://huggingface.co/$hfRepo/resolve/main/$ggufFilename"
}

object ModelCatalog {
    val curatedModels: List<CatalogModel> = listOf(
        CatalogModel(
            id = "qwen2.5-0.5b-instruct-q4_k_m",
            name = "Qwen 2.5 0.5B Instruct",
            lab = "Alibaba",
            family = "Qwen",
            totalParamsB = 0.5,
            activeParamsB = 0.5,
            quant = "Q4_K_M",
            sizeBytes = 398_000_000L,
            contextLength = 32768,
            isMoe = false,
            hfRepo = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
            ggufFilename = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            description = "Ultra-fast compact model for instant responses on any phone."
        ),
        CatalogModel(
            id = "llama-3.2-1b-instruct-q4_k_m",
            name = "Llama 3.2 1B Instruct",
            lab = "Meta",
            family = "Llama",
            totalParamsB = 1.24,
            activeParamsB = 1.24,
            quant = "Q4_K_M",
            sizeBytes = 808_000_000L,
            contextLength = 8192,
            isMoe = false,
            hfRepo = "bartowski/Llama-3.2-1B-Instruct-GGUF",
            ggufFilename = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            description = "Lightweight Meta Llama 3.2 tuned for mobile on-device chat."
        ),
        CatalogModel(
            id = "qwen2.5-1.5b-instruct-q4_k_m",
            name = "Qwen 2.5 1.5B Instruct",
            lab = "Alibaba",
            family = "Qwen",
            totalParamsB = 1.54,
            activeParamsB = 1.54,
            quant = "Q4_K_M",
            sizeBytes = 1_120_000_000L,
            contextLength = 32768,
            isMoe = false,
            hfRepo = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
            ggufFilename = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            description = "Strong coding and reasoning in a ~1.1 GB footprint."
        ),
        CatalogModel(
            id = "gemma-2-2b-it-q4_k_m",
            name = "Gemma 2 2B Instruct",
            lab = "Google",
            family = "Gemma",
            totalParamsB = 2.6,
            activeParamsB = 2.6,
            quant = "Q4_K_M",
            sizeBytes = 1_710_000_000L,
            contextLength = 8192,
            isMoe = false,
            hfRepo = "bartowski/gemma-2-2b-it-GGUF",
            ggufFilename = "gemma-2-2b-it-Q4_K_M.gguf",
            description = "Balanced general intelligence and instruction following."
        ),
        CatalogModel(
            id = "llama-3.2-3b-instruct-q4_k_m",
            name = "Llama 3.2 3B Instruct",
            lab = "Meta",
            family = "Llama",
            totalParamsB = 3.2,
            activeParamsB = 3.2,
            quant = "Q4_K_M",
            sizeBytes = 2_020_000_000L,
            contextLength = 8192,
            isMoe = false,
            hfRepo = "bartowski/Llama-3.2-3B-Instruct-GGUF",
            ggufFilename = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            description = "High quality mobile assistant & tool-calling model."
        ),
        CatalogModel(
            id = "qwen2.5-7b-instruct-q4_k_m",
            name = "Qwen 2.5 7B Instruct",
            lab = "Alibaba",
            family = "Qwen",
            totalParamsB = 7.6,
            activeParamsB = 7.6,
            quant = "Q4_K_M",
            sizeBytes = 4_680_000_000L,
            contextLength = 32768,
            isMoe = false,
            hfRepo = "bartowski/Qwen2.5-7B-Instruct-GGUF",
            ggufFilename = "Qwen2.5-7B-Instruct-Q4_K_M.gguf",
            description = "Desktop-class 7B model; fits in 8-12GB phones or streams via Flash mmap."
        ),
        CatalogModel(
            id = "qwen3-30b-a3b-q4_k_m",
            name = "Qwen 3 30B-A3B (MoE)",
            lab = "Alibaba",
            family = "Qwen MoE",
            totalParamsB = 30.5,
            activeParamsB = 3.3,
            quant = "Q4_K_M",
            sizeBytes = 18_500_000_000L,
            contextLength = 32768,
            isMoe = true,
            hfRepo = "Qwen/Qwen3-30B-A3B-GGUF",
            ggufFilename = "Qwen3-30B-A3B-Q4_K_M.gguf",
            description = "Sparse MoE (3.3B active): streams cold experts from UFS flash via mmap."
        )
    )
}
