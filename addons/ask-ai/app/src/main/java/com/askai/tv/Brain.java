package com.askai.tv;

import java.io.IOException;
import java.util.List;

/** Something that answers. Runs off the main thread. */
interface Brain {
    interface Out {
        void text(String more);
        void status(String doing);
        boolean stopped();
    }

    /** A failure worded for the person in front of the TV. */
    final class Trouble extends IOException {
        Trouble(String message) { super(message); }
    }

    void answer(List<Msg> chat, Tools tools, Out out) throws Exception;

    /** Stop now, also in the middle of a read. */
    void cancel();
}
