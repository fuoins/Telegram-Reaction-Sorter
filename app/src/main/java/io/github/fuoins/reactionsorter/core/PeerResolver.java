package io.github.fuoins.reactionsorter.core;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.fuoins.reactionsorter.util.LogX;
import io.github.fuoins.reactionsorter.util.Reflect;

/**
 * Builds the {@code TLRPC.InputPeer} identifying a dialog for the online history scan.
 *
 * <p>First choice is the host's own {@code MessagesController.getInstance(account)
 * .getInputPeer(dialogId)} — exact but only usable while {@code org.telegram.messenger.*}
 * keeps its names (all forks, and official Telegram before 13.2). Official Telegram 13.2+
 * obfuscates that package, so a structural fallback builds the peer directly from the chat
 * screen's own TL objects instead:
 *
 * <ul>
 *   <li>the chat screen (ChatActivity-like fragment) holds {@code currentUser} /
 *       {@code currentChat} — public {@code TLRPC.User} / {@code TLRPC.Chat} fields whose
 *       class names live in {@code org.telegram.tgnet.**}, which the official proguard rules
 *       always keep;</li>
 *   <li>{@code dialogId > 0} → the user with {@code id == dialogId};
 *       {@code user.self} → {@code TL_inputPeerSelf}, else {@code TL_inputPeerUser(user_id,
 *       access_hash)};</li>
 *   <li>{@code dialogId < 0} → the chat/channel with {@code id == -dialogId};
 *       {@code TL_channel / TL_channelForbidden / TL_community / TL_communityForbidden}
 *       → {@code TL_inputPeerChannel(channel_id, access_hash)}, otherwise a basic group →
 *       {@code TL_inputPeerChat(chat_id)}.</li>
 * </ul>
 */
public final class PeerResolver {

    private PeerResolver() {}

    /**
     * @param loader   host class loader
     * @param account  selected account index (used by the MessagesController path)
     * @param fragment the chat screen object ({@link ChatResolver.ChatHandle#fragment()}), may be null
     * @param dialogId chat id; &gt; 0 user, &lt; 0 group / channel
     * @return a {@code TLRPC.InputPeer}, or {@code null} when no strategy matched
     */
    public static Object inputPeer(ClassLoader loader, int account, Object fragment, long dialogId) {
        if (loader == null || dialogId == 0L) return null;
        Object peer = viaMessagesController(loader, account, dialogId);
        if (peer != null) return peer;
        peer = viaFragment(loader, fragment, dialogId);
        if (peer == null) {
            LogX.i("online scan: no InputPeer could be built for dialog " + dialogId);
        }
        return peer;
    }

    // ------------------------------------------------- MessagesController (named) ---

    private static Object viaMessagesController(ClassLoader loader, int account, long dialogId) {
        try {
            Class<?> mc = Class.forName("org.telegram.messenger.MessagesController", true, loader);
            Method getInstance = findStatic(mc, "getInstance", int.class);
            if (getInstance == null) return null;
            Object controller = getInstance.invoke(null, account);
            if (controller == null) return null;
            for (Method m : Reflect.allMethods(mc)) {
                if (!"getInputPeer".equals(m.getName())) continue;
                Class<?>[] p = m.getParameterTypes();
                if (p.length != 1 || p[0] != long.class) continue;
                if (Modifier.isStatic(m.getModifiers())) continue;
                m.setAccessible(true);
                Object peer = m.invoke(controller, dialogId);
                if (peer != null) return peer;
            }
        } catch (Throwable t) {
            LogX.d("online scan: MessagesController.getInputPeer unavailable: " + t);
        }
        return null;
    }

    private static Method findStatic(Class<?> type, String name, Class<?>... params) {
        try {
            Method m = type.getDeclaredMethod(name, params);
            if (Modifier.isStatic(m.getModifiers())) {
                m.setAccessible(true);
                return m;
            }
        } catch (Throwable ignored) {
            // not available
        }
        return null;
    }

    // ------------------------------------------------- structural (obfuscated build) ---

    private static Object viaFragment(ClassLoader loader, Object fragment, long dialogId) {
        if (fragment == null) return null;
        try {
            Class<?> userClass = Class.forName("org.telegram.tgnet.TLRPC$User", false, loader);
            Class<?> chatClass = Class.forName("org.telegram.tgnet.TLRPC$Chat", false, loader);

            Object user = null;
            Object chat = null;
            for (Field f : Reflect.instanceFields(fragment.getClass())) {
                Class<?> type = f.getType();
                boolean isUser = userClass.isAssignableFrom(type);
                boolean isChat = chatClass.isAssignableFrom(type);
                if (!isUser && !isChat) continue;
                Object value = Reflect.get(fragment, f);
                if (value == null) continue;
                long id = Reflect.getLong(value, "id");
                if (dialogId > 0 && userClass.isInstance(value) && id == dialogId) {
                    user = value;
                    break;
                }
                if (dialogId < 0 && chatClass.isInstance(value) && id == -dialogId) {
                    chat = value;
                }
            }

            if (dialogId > 0) {
                if (user == null) return null;
                boolean self = Boolean.TRUE.equals(Reflect.getByName(user, "self"));
                if (self) {
                    return newInstance(loader, "org.telegram.tgnet.TLRPC$TL_inputPeerSelf");
                }
                Object peer = newInstance(loader, "org.telegram.tgnet.TLRPC$TL_inputPeerUser");
                if (peer == null) return null;
                setLong(peer, "user_id", dialogId);
                setLong(peer, "access_hash", Reflect.getLong(user, "access_hash"));
                return peer;
            }

            if (chat == null) return null;
            String className = chat.getClass().getName();
            boolean channel = className.contains("channel") || className.contains("community");
            if (channel) {
                Object peer = newInstance(loader, "org.telegram.tgnet.TLRPC$TL_inputPeerChannel");
                if (peer == null) return null;
                setLong(peer, "channel_id", -dialogId);
                setLong(peer, "access_hash", Reflect.getLong(chat, "access_hash"));
                return peer;
            }
            Object peer = newInstance(loader, "org.telegram.tgnet.TLRPC$TL_inputPeerChat");
            if (peer == null) return null;
            setLong(peer, "chat_id", -dialogId);
            return peer;
        } catch (Throwable t) {
            LogX.i("online scan: structural InputPeer fallback failed: " + t);
            return null;
        }
    }

    private static Object newInstance(ClassLoader loader, String className) {
        try {
            Class<?> type = Class.forName(className, false, loader);
            Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Throwable t) {
            LogX.d("cannot instantiate " + className + ": " + t);
            return null;
        }
    }

    private static void setLong(Object target, String name, long value) {
        try {
            Field f = Reflect.findField(target.getClass(), name);
            if (f == null) return;
            f.setAccessible(true);
            f.setLong(target, value);
        } catch (Throwable t) {
            LogX.d("cannot set " + name + ": " + t);
        }
    }
}