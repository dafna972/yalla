package yalla.channel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import yalla.channel.calendar.CalendarChannel;
import yalla.channel.calendar.CalendarSimulator;
import yalla.outbox.Channel.Lookup;
import yalla.outbox.Channel.SendResult;

class CalendarChannelTest {

    static final String EVENT = """
            {"summary":"Parent meeting","start":"2026-12-15T18:00:00+02:00","end":"2026-12-15T19:00:00+02:00"}""";

    CalendarSimulator calendar = new CalendarSimulator();
    CalendarChannel channel = new CalendarChannel(calendar, "family-calendar");

    @Test
    void sendingTheSameActionTwiceCreatesOneEvent() {
        SendResult first = channel.send("yalla-action-12", EVENT);
        SendResult second = channel.send("yalla-action-12", EVENT);

        assertThat(calendar.eventCount()).isEqualTo(1);
        assertThat(first).isEqualTo(second);
    }

    @Test
    void differentActionsCreateDifferentEvents() {
        channel.send("yalla-action-12", EVENT);
        channel.send("yalla-action-13", EVENT);

        assertThat(calendar.eventCount()).isEqualTo(2);
    }

    @Test
    void lookupFindsTheEventByItsDerivedId() {
        assertThat(channel.lookup("yalla-action-12")).isInstanceOf(Lookup.NotFound.class);

        channel.send("yalla-action-12", EVENT);

        assertThat(channel.lookup("yalla-action-12")).isInstanceOf(Lookup.Found.class);
    }
}
