package com.geodemo.service;

import com.geodemo.domain.PromptResponse;
import java.util.List;
import java.util.function.Predicate;

/** Each question has one vote, even when collection is retried across several engines. */
public record Exposure(long questions, long mentioned, long first, long top3, long answers, long hits) {
    public static Exposure from(List<PromptResponse> rows) {
        var valid = rows.stream().filter(PromptResponse::succeeded)
                .filter(r -> !r.demoSeed && r.questionId != null).toList();
        return new Exposure(distinct(valid, r -> true), distinct(valid, PromptResponse::mentioned),
                distinct(valid, r -> r.mentioned() && Integer.valueOf(1).equals(r.mentionRank)),
                distinct(valid, r -> r.mentioned() && r.mentionRank != null && r.mentionRank >= 1 && r.mentionRank <= 3),
                valid.size(), valid.stream().filter(PromptResponse::mentioned).count());
    }

    private static long distinct(List<PromptResponse> rows, Predicate<PromptResponse> test) {
        return rows.stream().filter(test).map(r -> r.questionId).distinct().count();
    }

    private static double percent(long count, long total) {
        return total == 0 ? 0 : Math.round(1000.0 * count / total) / 10.0;
    }

    public double mentionRate() { return percent(mentioned, questions); }
    public double top3Rate() { return percent(top3, questions); }
    public double firstRate() { return percent(first, questions); }
    public double answerRate() { return percent(hits, answers); }

    public String describe() {
        if (questions == 0) return "没有可用的真实回答。";
        return "问题提及率 " + mentionRate() + "%（" + mentioned + "/" + questions + "），首位推荐率 "
                + firstRate() + "%，TOP3 推荐率 " + top3Rate() + "%。回答提及率 " + answerRate()
                + "%（" + hits + "/" + answers + "）。";
    }
}
