package newearth;

import java.util.*;
import java.util.function.Function;

/**
 * Crews of tier 9 and 10 ships, from the star map until everyone has arrived. The pilot
 * chooses for all of them, and only this ship's crew hears of it. It has no Minecraft state.
 */
public final class CrewFlights {
    /** Ticks after the choice until the pilot, and then every passenger, must have reached the destination. */
    static final int PILOT = 5, PASSENGERS = 100;

    public interface Port {
        /** The player's dimension, or null while offline. */
        Integer dimension(UUID player);
        void start(UUID player, Flight flight);
        /** This player will not arrive with the others. */
        void cancel(UUID player, Flight flight);
    }

    public static final class Flight {
        public final long id;
        public final int tier, origin;
        public final Set<UUID> crew;
        public int target;
        final UUID pilot;
        final Set<UUID> travelling = new LinkedHashSet<>();
        int ticks;
        Flight(long id, UUID pilot, Collection<UUID> crew, int tier, int origin) {
            this.id = id;
            this.pilot = pilot;
            this.crew = new LinkedHashSet<>(crew);
            this.tier = tier;
            this.origin = origin;
        }
    }

    private final Port port;
    private final Map<UUID, Flight> choosing = new HashMap<>();
    private final List<Flight> flights = new ArrayList<>();
    /** Never zero, and different after a restart, so a client cannot mistake one flight for another. */
    private long last = System.currentTimeMillis() << 12;

    public CrewFlights(Port port) { this.port = port; }

    /** The ship has reached space and its pilot is about to choose. A pilot alone needs no common clock. */
    public void board(UUID pilot, Collection<UUID> crew, int tier, int origin) {
        choosing.remove(pilot);
        if (crew.size() > 1) choosing.put(pilot, new Flight(++last, pilot, crew, tier, origin));
    }

    /** @return the flight that has just started for the whole crew, or null if this player leads none */
    public Flight depart(UUID pilot, int target, boolean allowed) {
        Flight flight = choosing.remove(pilot);
        if (flight == null || !allowed || target == flight.origin) return null;
        flight.target = target;
        flight.travelling.addAll(flight.crew);
        flights.add(flight);
        for (UUID member : flight.crew) port.start(member, flight);
        return flight;
    }

    public void tick() {
        for (Iterator<Flight> iterator = flights.iterator(); iterator.hasNext();) {
            Flight flight = iterator.next();
            flight.ticks++;
            List<UUID> missing = new ArrayList<>();
            for (Iterator<UUID> members = flight.travelling.iterator(); members.hasNext();) {
                UUID member = members.next();
                Integer dimension = port.dimension(member);
                if (dimension != null && dimension != flight.target) continue;
                if (dimension == null) missing.add(member);
                members.remove();
            }
            if (flight.ticks >= PASSENGERS || flight.ticks >= PILOT && flight.travelling.contains(flight.pilot)) {
                missing.addAll(flight.travelling);
                flight.travelling.clear();
            }
            for (UUID member : missing) port.cancel(member, flight);
            if (flight.travelling.isEmpty()) iterator.remove();
        }
    }

    /** Still on the way to a destination that others may already have reached. */
    public boolean travelling(UUID player) {
        for (Flight flight : flights) if (flight.travelling.contains(player)) return true;
        return false;
    }

    /** A pilot may come back and finish the choice. A passenger drops out. Flights under way notice it themselves. */
    public void left(UUID player) {
        for (Iterator<Flight> iterator = choosing.values().iterator(); iterator.hasNext();) {
            Flight flight = iterator.next();
            if (!flight.pilot.equals(player) && flight.crew.remove(player) && flight.crew.size() < 2) iterator.remove();
        }
    }

    /** GS lists waiting passengers by player object, and a pilot who reconnects is a new one. */
    static <P> void returned(Map<P, ArrayList<P>> waiting, P pilot, Function<P, UUID> id) {
        for (P known : new ArrayList<>(waiting.keySet()))
            if (known != pilot && id.apply(known).equals(id.apply(pilot))) waiting.put(pilot, waiting.remove(known));
    }

    /** GS must not transfer a passenger object whose player has gone. */
    static <P> void dropped(Map<P, ArrayList<P>> waiting, UUID passenger, Function<P, UUID> id) {
        for (ArrayList<P> crew : waiting.values()) crew.removeIf(member -> id.apply(member).equals(passenger));
        waiting.values().removeIf(ArrayList::isEmpty);
    }

    public void clear() {
        choosing.clear();
        flights.clear();
    }
}
