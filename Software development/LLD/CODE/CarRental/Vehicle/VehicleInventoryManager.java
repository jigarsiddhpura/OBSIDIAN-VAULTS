package Vehicle;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;

import Reservation.Reservation;
import Reservation.ReservationRepository;

public class VehicleInventoryManager {
    // vehicleid -> Vehicle
    private final ConcurrentMap<Integer, Vehicle> vehicles = new ConcurrentHashMap<>();

    // vehicleid -> List<reservationids>
    private final ConcurrentMap<Integer, List<Integer>> vehicleBookingIds = new ConcurrentHashMap<>();  

    // per-vehicle lock
    private final ConcurrentMap<Integer, ReentrantLock> vehicleLocks = new ConcurrentHashMap<>();

    private ReservationRepository reservationRepository;

    public void addVehicle(Vehicle vehicle) {
        vehicles.put(vehicle.getVehicleId(), vehicle);
    }

    public Optional<Vehicle> getVehicle(int vehicleId) {
        return Optional.ofNullable(vehicles.get(vehicleId));
    }

    // using setter injection instead of constructor injection to decouple 'object creation' of 'ReservationRepository' & 'VehicleInventoryManager' with 'object wiring'. TRADEOFF
    // if using constructor injection, 'ReservationRepository' & 'VehicleInventoryManager' object creation order is fixed. if in future, we need to change the order, we need to change the constructor signature also
    public void setReservationRepository(ReservationRepository reservationRepository) {
        this.reservationRepository = reservationRepository;
    }

    private ReentrantLock lockforVehicle(int vehicleId) {
        vehicleLocks.putIfAbsent(vehicleId, new ReentrantLock());
        return vehicleLocks.get(vehicleId); 
    }


    // --------------------------- AVAILABLILITY CHECK ------------------------------
    public boolean isAvailable(int vehicleId, LocalDate from, LocalDate to) {
        Vehicle vehicle = vehicles.get(vehicleId);

        if (vehicle == null) return false;
        if (vehicle.getVehicleStatus() == VehicleStatus.MAINTENANCE) return false;

        DateInterval requested = new DateInterval(from, to);

        List<Integer> reservationIds = vehicleBookingIds.get(vehicleId);
        if (reservationIds == null || reservationIds.isEmpty()) return true;

        for (Integer reservationId : reservationIds) {
            Reservation reservation = reservationRepository.findById(reservationId).get();

            DateInterval reserved = new DateInterval(reservation.getFrom(), reservation.getTo());
            if (requested.overlaps(reserved)) return false;
        }
        return true;
    }
    
    // --------------------------- SEARCH ------------------------------
    public List<Vehicle> getAvailableVehicle(VehicleType vehicleType, LocalDate from, LocalDate to) {
        return vehicles.values().stream()
                .filter(vehicle -> vehicle.getVehicleType() == vehicleType)
                .filter(vehicle -> isAvailable(vehicle.getVehicleId(), from, to))
                .toList();
    }

    // --------------------------- ATOMIC BOOKING ------------------------------
    public boolean reserve(int vehicleId, int reservationId, LocalDate from, LocalDate to) {
        ReentrantLock lock = lockforVehicle(vehicleId);
        lock.lock();
        try{
            if (isAvailable(vehicleId, from, to)) {
                vehicleBookingIds.putIfAbsent(vehicleId, new ArrayList<>());
                vehicleBookingIds.get(vehicleId).add(reservationId);

                vehicles.get(vehicleId).setVehicleStatus(VehicleStatus.BOOKED);

                return true;
            } else {
                return false;
            }
        } finally {
            lock.unlock();
        }
    }

    // --------------------------- ATOMIC RELEASE ------------------------------
    public void release(int vehicleId, int reservationId) {
        ReentrantLock lock = lockforVehicle(vehicleId);
        lock.lock();
        try{
            vehicleBookingIds.get(vehicleId).remove(Integer.valueOf(reservationId));
            if (vehicleBookingIds.get(vehicleId).isEmpty()) {
                vehicles.get(vehicleId).setVehicleStatus(VehicleStatus.AVAILABLE);
            }
        } finally {
            lock.unlock();
        }
    }



}
