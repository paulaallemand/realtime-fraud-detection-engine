package com.motorfraude.domain.rule;

import java.util.Set;

import com.motorfraude.domain.model.Channel;

public record ChannelIn(Set<Channel> channels) implements Condition {

    public ChannelIn {
        if (channels == null || channels.isEmpty()) throw new IllegalArgumentException("informe ao menos um canal");
        channels = Set.copyOf(channels);
    }

    @Override
    public boolean test(EvaluationContext ctx) {
        return channels.contains(ctx.transaction().channel());
    }

    @Override
    public boolean requiresState() {
        return false;
    }
}
