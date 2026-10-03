package BookMyShow.Entities;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

import BookMyShow.Enum.SeatStatus;

public class Show {
    private final Movie movie;
    private final LocalDate showDate;
    private final LocalTime startTime;

    private final Map<Integer, SeatStatus> seatStatusMap = new HashMap<>(); 
    private final Map<Integer, ReentrantLock> seatLocks = new HashMap<>(); 

    public Show(Movie movie, Screen screen, LocalDate showDate, LocalTime startTime) {
        this.movie = movie;
        this.showDate = showDate;
        this.startTime = startTime;

        for (Seat seat: screen.getSeats()) {
            seatStatusMap.put(seat.getSeatId(), SeatStatus.AVAILABLE);
            seatLocks.put(seat.getSeatId(), new ReentrantLock());
        }
    }

    public Movie getMovie() {
        return movie;
    }

    public LocalDate getShowDate() {
        return showDate;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public boolean lockSeats(List<Integer> seatIds) {
        // sorting to prevent deadlock
        List<Integer> sorted = seatIds.stream().sorted().toList();

        List<ReentrantLock> acquiredLocks = new ArrayList<>();

        // NOTE: motive of phase 1 & 4 is just to make phase 2 & 3 atomic. ReentrantLock's only job is to make the "check status → flip status" sequence atomic, so two threads can't race on the same seat. It should be held only for that tiny critical section.
        try {
            // phase 1: acquire locks
            for(Integer seatId: sorted) {
                ReentrantLock lock = seatLocks.get(seatId);
                lock.lock();
                acquiredLocks.add(lock);
            }
            // phase 2: validate availability
            for(Integer seatId: sorted) {
                if (seatStatusMap.get(seatId) != SeatStatus.AVAILABLE){
                    return false;
                }
            }
            // phase 3: mark locked
            for(Integer seatId: seatIds) {
                seatStatusMap.put(seatId, SeatStatus.LOCKED);
            }
            return true;

        } finally {
            // phase 4: release locks
            for(ReentrantLock lock: acquiredLocks) {
                lock.unlock();
            }
        } 
    }

    public boolean confirmSeats(List<Integer> seatIds) {
        for(Integer seatId: seatIds) {
            seatStatusMap.put(seatId, SeatStatus.BOOKED);
        }
        return true;
    }

    public boolean cancelSeats(List<Integer> seatIds) {
        for(Integer seatId: seatIds) {
            seatStatusMap.put(seatId, SeatStatus.AVAILABLE);
        }
        return true;
    }


}
