package com.askai.tv;

/** One line of a conversation. The photo stays in memory only and is never written to storage. */
final class Msg {
    final boolean mine;
    String text;
    String photo;   // base64 JPEG, or null

    Msg(boolean mine, String text) {
        this.mine = mine;
        this.text = text;
    }
}
