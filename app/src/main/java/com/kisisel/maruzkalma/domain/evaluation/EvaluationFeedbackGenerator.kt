package com.kisisel.maruzkalma.domain.evaluation

import kotlin.math.abs

object EvaluationFeedbackGenerator {

    private val muchEasierPool = listOf(
        "Zihnin olduğundan ağır öngörmüş; eşiği geçince direnç hızla düşüyor.",
        "Başlamadan önceki tahmin gerçektekinden yüksekti; beyin bunu yeni kanıt olarak kaydeder.",
        "Beklenti ihlali oluştu; erteleme eşiğini geçmek düşündüğünden daha hafifmiş.",
        "Korkulan ağırlık gerçekte yoktu; bir dahaki başlangıçta bu deneyim işini kolaylaştırır."
    )

    private val slightlyEasierPool = listOf(
        "Başlamak en zor kısımdı, girdikten sonra biraz daha hafifledi.",
        "Eşiği geçince yük hafifçe azaldı; ivme böyle kazanılır.",
        "Tahmininden bir kademe daha kolay aktı; küçük farklar alışkanlık güvenini büyütür."
    )

    private val asExpectedPool = listOf(
        "Beklediğin kadar zorladı ama ertelemeden bitirdin; alışkanlık kanıtı böyle yazılır.",
        "Tahminin isabetliydi ve buna rağmen tamamladın; öz-yeterlik tam olarak budur.",
        "Zorluk beklediğin düzeydeydi ama geri çekilmedin; tutarlılık kaydı güçlendi."
    )

    private val harderThanExpectedPool = listOf(
        "Tahmininden ağır çıktı ama bırakmadın; en güçlü öz-yeterlik kaydı budur.",
        "Beklediğinden daha çok efor istedi yine de tamamladın; dayanıklılık böyle inşa edilir.",
        "Yük tahminini aştı ama yarıda kalmadı; zorlu günde bitirmek en değerli kanıttır."
    )

    fun buildFeedback(
        preResistance: Int,
        postDifficulty: Int,
        seed: Long = System.currentTimeMillis()
    ): String {
        val pre = preResistance.coerceIn(1, 10)
        val post = postDifficulty.coerceIn(1, 10)
        val diff = post - pre

        val (header, pool) = when {
            post <= pre - 2 -> "Beklenti $pre → Gerçek $post ($diff)" to muchEasierPool
            post == pre - 1 -> "Beklenti $pre → Gerçek $post (-1)" to slightlyEasierPool
            post == pre -> "Beklenti $pre → Gerçek $post" to asExpectedPool
            else -> "Beklenti $pre → Gerçek $post (+$diff)" to harderThanExpectedPool
        }

        val index = (abs(seed) % pool.size.toLong()).toInt()
        return "$header • ${pool[index]}"
    }
}
