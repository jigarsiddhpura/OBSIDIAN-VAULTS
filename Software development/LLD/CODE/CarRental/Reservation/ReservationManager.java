package Reservation;

import java.time.LocalDate;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import Vehicle.VehicleInventoryManager;

public class ReservationManager {
    private final ReservationRepository reservationRepository;
    private final VehicleInventoryManager inventory;
    private final AtomicInteger reservationIdGenerator = new AtomicInteger(20000);

    public ReservationManager(VehicleInventoryManager inventory) {
        this.inventory = inventory;
        // creating a instance of ReservationRepository here as ReservationManager is the owner
        this.reservationRepository = new ReservationRepository();
        // now injecting same reservationRepository instance to VehicleInventoryManager
        this.inventory.setReservationRepository(this.reservationRepository);
    }

    // all methods public bcz "business capabilities needs to be exposed"
    public Reservation createReservation(int vehicleId, int userId, LocalDate from, LocalDate to, ReservationType reservationType) throws Exception {
        int reservationId = reservationIdGenerator.getAndIncrement();
        boolean reserved = inventory.reserve(vehicleId, reservationId, from, to);

        if (!reserved) {
            throw new Exception("Vehicle is not available for the given date range");
        }

        Reservation reservation = new Reservation(reservationId, vehicleId, userId, from, to, reservationType);
        reservationRepository.save(reservation);
        return reservation;
    }

    public Optional<Reservation> findById(int reservationId) {
        return reservationRepository.findById(reservationId);
    }

    // findBy returns the contained reservation when present; throws an exception when absent
    public void cancelReservation(int reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new RuntimeException("Reservation not found"));

        reservation.setStatus(ReservationStatus.CANCELLED);
        inventory.release(reservation.getVehicleId(), reservationId);
        
        // 🔴 NOT REMOVING the reservation from the repository to maintain history of reservations
        // reservationRepository.remove(reservation);
    }

    public void startTrip(int reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new RuntimeException("Reservation not found"));

        reservation.setStatus(ReservationStatus.IN_PROGRESS);
    }

    public void completeTrip(int reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId)
                .orElseThrow(() -> new RuntimeException("Reservation not found"));

        reservation.setStatus(ReservationStatus.COMPLETED);
        inventory.release(reservation.getVehicleId(), reservationId);
    }

    //  use it only for cleanup or data-retention policies, not as part of normal completion
    public void remove(int reservationId) {
        reservationRepository.remove(reservationId);
    }

}
