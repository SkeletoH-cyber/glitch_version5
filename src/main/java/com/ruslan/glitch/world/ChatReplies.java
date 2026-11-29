package com.ruslan.glitch.world;

import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.random.Random;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Glitch отвечает на сообщения игроков в чате. Отвечает только по-английски. */
public final class ChatReplies {
    private record Rule(String[] keys, String[] replies) {}

    private static long nextReply = 0;

    private static Rule rule(String keys, String... replies) {
        return new Rule(keys.split("\\|"), replies);
    }

    private static final Rule[] RULES = {
            rule("not afraid|don't care|dont care|who cares|whatever", "you will be", "we'll see", "you say that now"),
            rule("who are you|what are you|who is this|are you glitch", "you already know", "i'm the one who watches", "i'm the error in your world"),
            rule("what do you want|why are you here|why", "your world", "because it's fun", "to see what you do"),
            rule("where are you|where r u|show yourself|come out", "closer than you think", "behind you", "look up"),
            rule("go away|leave|get out|stop|leave me alone", "no", "you can't make me", "i don't think so"),
            rule("help|please|pls", "no one can help you", "nobody is coming"),
            rule("sorry|forgive", "too late", "i don't forgive"),
            rule("stupid|idiot|dumb|shut up", "that's rude", "careful", "you'll regret that"),
            rule("afraid|scared|scary|creepy", "good", "you should be", "i can tell"),
            rule("are you real|real", "are you?", "real enough"),
            rule("banish|kill you|defeat|destroy|beat you|anchor", "you can't stop me", "try it", "i'd like to see you try"),
            rule("cross|crosses", "they're beautiful, aren't they?", "don't touch them"),
            rule("world|map|seed", "this world is mine now", "it was always mine"),
            rule("dream|sleep|bed|nightmare", "i'll see you there", "sleep well", "i'll be waiting"),
            rule("friend|friends", "we are not friends", "i'm always here"),
            rule("name", "you know my name", "glitch"),
            rule("thanks|thank you", "you're welcome", "don't thank me yet"),
            rule("lol|haha|funny", "i don't see anything funny", "laugh while you can"),
            rule("hello|hi|hey|yo|sup", "hi", "hello. i've been waiting", "it's me"),
            rule("glitch", "yes?", "you called?", "i'm listening"),
            rule("how", "you don't", "you can't", "you already know how")
    };

    private static final String[] DEFAULTS = {"i'm listening", "go on", "interesting", "keep talking", "i'm still here",
            "do you hear that?", "i can see you typing", "maybe", "soon"};

    private ChatReplies() {}

    public static void register() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            MinecraftServer server = sender.getServer();
            if (server == null) return;
            GlitchState st = GlitchState.get(server);
            if (!st.joined || st.banished || st.destroyed) return;
            long now = server.getOverworld().getTime();
            if (now < nextReply) return;
            String text = message.getSignedContent();
            Random r = server.getOverworld().random;
            String reply = replyFor(text, r);
            if (reply == null) return;
            nextReply = now + 100;
            Dreams.later(server, 30 + r.nextInt(50), () -> GlitchDirector.say(server, reply));
        });
    }

    public static void reset() {
        nextReply = 0;
    }

    private static String replyFor(String text, Random r) {
        if (text == null || text.isBlank()) return null;
        for (int i = 0; i < text.length(); i++) { // не английский: Глич понимает только английский
            char c = text.charAt(i);
            if (c > 127 && Character.isLetter(c)) return r.nextInt(10) < 8 ? "i only speak english" : null;
        }
        String lower = text.toLowerCase(Locale.ROOT).trim();
        Set<String> tokens = new HashSet<>(Arrays.asList(lower.split("[^a-z']+")));
        for (Rule rule : RULES) {
            for (String key : rule.keys()) {
                boolean hit = key.contains(" ") ? lower.contains(key) : tokens.contains(key);
                if (hit) return rule.replies()[r.nextInt(rule.replies().length)];
            }
        }
        if (lower.endsWith("?") && r.nextInt(100) < 60) return DEFAULTS[r.nextInt(DEFAULTS.length)];
        return r.nextInt(100) < 30 ? DEFAULTS[r.nextInt(DEFAULTS.length)] : null;
    }
}
