package Reservation;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class ReservationRepository {
    // reservationid -> Reservation
    private final Map<Integer, Reservation> reservations = new ConcurrentHashMap<>();
    // ⭐ above is inline-initializer. funcitonally the outcome is same as Constructor assignment

    // add or remove reservation
    public void save(Reservation reservation) {
        reservations.put(reservation.getReservationId(), reservation);
    }

    public void remove(int reservationId) {
        reservations.remove(reservationId);
    }

    public Optional<Reservation> findById(int reservationId) {
        return Optional.ofNullable(reservations.get(reservationId));
    }

    // for reporting/debug
    public Map<Integer, Reservation> getAll() {
        return reservations;
    }
}
