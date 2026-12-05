// Checks of Talking Maps' plain logic: reading typed times, what to call
// rain and snow, roundabout steps, time zones and failure sentences.
// Run on a phone or the virtual phone with t/unit.sh, which uses the
// phone's own Java, so org.json is the real one.
package io.github.jhdrummer3.talkingmaps;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CoreTest {
    static int bad = 0, good = 0;

    static void same(Object got, Object want, String what) {
        if (String.valueOf(got).equals(String.valueOf(want))) good++;
        else {
            bad++;
            System.out.println("FAIL " + what + ": got [" + got + "] want [" + want + "]");
        }
    }

    static JSONObject step(String type, String mod, String name, Object exit) throws Exception {
        JSONObject m = new JSONObject().put("type", type);
        if (mod != null) m.put("modifier", mod);
        if (exit != null) m.put("exit", exit);
        return new JSONObject().put("maneuver", m).put("name", name);
    }

    public static void main(String[] args) throws Exception {
        // Thursday 3 December 2026, 2 PM.
        LocalDateTime now = LocalDateTime.of(2026, 12, 3, 14, 0);
        same(Core.parseWhen("5:30 pm", now), "2026-12-03T17:30", "5:30 pm");
        same(Core.parseWhen("17:30", now), "2026-12-03T17:30", "17:30");
        same(Core.parseWhen("5", now), "2026-12-03T17:00", "bare 5 means afternoon");
        same(Core.parseWhen("9", now), "2026-12-03T21:00", "bare 9 at 2 PM means tonight");
        same(Core.parseWhen("8 am", now), "2026-12-04T08:00", "8 am already past goes to tomorrow");
        same(Core.parseWhen("tomorrow 8 am", now), "2026-12-04T08:00", "tomorrow 8 am");
        same(Core.parseWhen("Friday 9 AM", now), "2026-12-04T09:00", "Friday 9 AM");
        same(Core.parseWhen("fri 9am", now), "2026-12-04T09:00", "fri 9am");
        same(Core.parseWhen("Thursday 1 pm", now), "2026-12-10T13:00", "this weekday already past goes a week on");
        same(Core.parseWhen("noon", now), "2026-12-04T12:00", "noon");
        same(Core.parseWhen("at 6:15 p.m.", now), "2026-12-03T18:15", "at 6:15 p.m.");
        same(Core.parseWhen("530pm", now), "2026-12-03T17:30", "530pm");
        same(Core.parseWhen("today 8 am", now), "2026-12-03T08:00", "today 8 am stays in the past");
        same(Core.parseWhen("25:00", now), null, "25:00");
        same(Core.parseWhen("13 pm", now), null, "13 pm");
        same(Core.parseWhen("whenever", now), null, "whenever");

        same(Core.wetWord("snow", 20, "°F"), "snow", "snow");
        same(Core.wetWord("rain", 30, "°F"), "rain", "rain falling at 30");
        same(Core.wetWord("cloudy", 30, "°F"), "rain or snow", "a chance at 30 F");
        same(Core.wetWord("cloudy", 50, "°F"), "rain", "a chance at 50 F");
        same(Core.wetWord("cloudy", 2, "°C"), "rain or snow", "a chance at 2 C");
        same(Core.wetWord("", null, "°F"), "rain", "no temperature");

        same(Core.osrmStepText(step("exit roundabout", "right", "Circle Drive", null)), "Leave the roundabout onto Circle Drive", "leaving a roundabout");
        same(Core.osrmStepText(step("roundabout", "right", "Circle Drive", 2)), "At the roundabout, take exit 2 onto Circle Drive", "taking a roundabout");
        same(Core.osrmStepText(step("roundabout turn", "left", "Maple Street", null)), "At the small roundabout, turn left onto Maple Street", "small roundabout");
        same(Core.osrmStepText(step("roundabout turn", null, "Maple Street", 1)), "At the roundabout, take exit 1 onto Maple Street", "small roundabout with no way");
        same(Core.osrmStepText(step("continue", "uturn", "Main Street", null)), "Make a U-turn onto Main Street", "U-turn");
        same(Core.osrmStepText(step("continue", "slight left", "Main Street", null)), "Continue slight left onto Main Street", "continue");
        same(Core.osrmStepText(step("turn", "right", "Oak Street", null)), "Turn right onto Oak Street", "turn");

        // Google's own example: (38.5, -120.2), (40.7, -120.95), (43.252, -126.453)
        List<double[]> pts = Core.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@");
        same(pts.size(), 3, "points decoded");
        same(String.format("%.3f,%.3f", pts.get(2)[0], pts.get(2)[1]), "43.252,-126.453", "last point");
        same(Core.decodePolyline("_p~iF~ps|U_ulL").size(), 1, "a list cut short keeps what it has");

        same(Core.clockName("Pacific/Kiritimati").isEmpty(), false, "a far zone is named");
        same(Core.clockName(java.time.ZoneId.systemDefault().getId()), "", "this phone's zone isn't named");
        same(Core.clockName("Not/AZone"), "", "an unknown zone");
        same(Core.fmtLocalTime("2026-12-04T00:15:00Z", "America/Chicago", false), "Thursday 6:15 PM", "end time on the place's clock");
        same(Core.fmtLocalTime("2026-12-04T00:15:00-06:00", null, false), "Friday 12:15 AM", "no zone keeps the sender's clock");

        List<String[]> failed = new ArrayList<>();
        failed.add(new String[]{"Home", "No internet."});
        failed.add(new String[]{"Work", "No internet."});
        failed.add(new String[]{"Cabin", "Busy"});
        same(Core.couldnt("get the weather for", failed),
            Arrays.asList("Couldn't get the weather for Home and Work. No internet.", "Couldn't get the weather for Cabin. Busy."),
            "failure sentences");

        same(Core.money(new JSONObject().put("currencyCode", "USD").put("units", "4").put("nanos", 500000000)), "$4.50", "money");
        same(Core.gasPrices(new JSONObject().put("fuelPrices", new JSONArray()
            .put(new JSONObject().put("type", "REGULAR_UNLEADED").put("price", new JSONObject().put("currencyCode", "USD").put("units", "3").put("nanos", 190000000)))
            .put(new JSONObject().put("type", "DIESEL").put("price", new JSONObject().put("currencyCode", "USD").put("units", "3").put("nanos", 790000000))))),
            "regular $3.19, diesel $3.79", "gas prices");

        // A straight road with one sharp bend in the middle of a fast step.
        Core.Route r = new Core.Route();
        for (int i = 0; i <= 40; i++) r.geo.add(new double[]{40 + i * 0.0005, -90});          // north about 2.2 km
        for (int i = 1; i <= 40; i++) r.geo.add(new double[]{40.02, -90 + i * 0.00065});     // then east
        double len = Core.metersAlong(r.geo)[r.geo.size() - 1];
        r.steps.add(new Core.Step("Head north", len, len / 25));
        List<Core.Hazard> curves = Core.sharpCurves(r);
        same(curves.size(), 1, "one sharp curve");
        if (!curves.isEmpty()) same(curves.get(0).kind, "sharp curve to the right", "curve direction");
        r.steps.set(0, new Core.Step("Head north", len, len / 5));
        same(Core.sharpCurves(r).size(), 0, "slow streets have no curve warnings");
        same(Core.simplify(r.geo, 12).size(), 3, "a bent line keeps its corner");

        same(Core.hazardKind(new JSONObject().put("railway", "level_crossing")), "railroad crossing", "crossing");
        same(Core.hazardKind(new JSONObject().put("traffic_calming", "hump")), "speed bump", "bump");
        same(Core.hazardKind(new JSONObject().put("traffic_calming", "chicane")), null, "not a bump");

        System.out.println(good + " passed, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
