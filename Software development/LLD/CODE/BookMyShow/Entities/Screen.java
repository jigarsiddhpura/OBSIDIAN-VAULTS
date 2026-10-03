package BookMyShow.Entities;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Screen {
    private Integer screenId;
    private List<Seat> seats;
    private Map<LocalDate, List<Show>> showsByDate = new HashMap<>();

    public Screen(Integer screenId, List<Seat> seats) {
        this.screenId = screenId;
        this.seats = seats;
    }

    public Integer getScreenId() {
        return screenId;
    }

    public List<Seat> getSeats() {
        return seats;
    }

    public void addShow(Show s) {
        showsByDate
        .computeIfAbsent(s.getShowDate(), d -> new ArrayList<>())
        .add(s); 
    }

    public List<Show> getShows(LocalDate date) {
        return showsByDate.getOrDefault(date, new ArrayList<>());
    }

}
