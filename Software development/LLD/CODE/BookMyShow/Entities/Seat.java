package BookMyShow.Entities;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import BookMyShow.Enum.SeatCategory;

public class Seat {
    private Integer seatId;
    private SeatCategory seatCategory;

    public Seat(Integer seatId, SeatCategory seatCategory) {
        this.seatId = seatId;
        this.seatCategory = seatCategory;
    }

    public Integer getSeatId() {
        return seatId;
    }
    
}
