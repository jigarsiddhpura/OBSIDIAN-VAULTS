package Reservation;

import java.time.LocalDate;

public class Reservation {
    private int reservationId;
    private int vehicleId;
    private int userId;
    private LocalDate from;
    private LocalDate to;
    private ReservationStatus status;
    private ReservationType type;

    public Reservation(int reservationId, int vehicleId, int userId, LocalDate from, LocalDate to, ReservationType type) {
        this.reservationId = reservationId;
        this.vehicleId = vehicleId;
        this.userId = userId;
        this.from = from;
        this.to = to;
        this.status = ReservationStatus.SCHEDULED;
        this.type = type;
    }

    // Getters and Setters
    public int getReservationId() {
        return reservationId;
    }

    public int getVehicleId() {
        return vehicleId;
    }

    public int getUserId() {
        return userId;
    }

    public LocalDate getFrom() {
        return from;
    }

    public LocalDate getTo() {
        return to;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public ReservationType getType() {
        return type;
    }

    public void setStatus(ReservationStatus status) {
        this.status = status;
    }

}
