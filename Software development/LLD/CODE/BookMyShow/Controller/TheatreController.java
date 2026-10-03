package BookMyShow.Controller;

import BookMyShow.Entities.Theatre;
import BookMyShow.Service.TheatreService;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import BookMyShow.Entities.Movie;
import BookMyShow.Entities.Show;
import BookMyShow.Enum.City;

public class TheatreController {
    private final TheatreService theatreService;

    public TheatreController() {
        this.theatreService = new TheatreService();
    }


    public void addTheatre(Theatre t) {
        theatreService.addTheatre(t);
    }
    public List<Theatre> getTheatres(City city, Movie movie, LocalDate date) {
        return theatreService.getTheatres(city, movie, date);
    }
    public List<Show> getShows(Movie movie, LocalDate date,Theatre theatre) {
        return theatreService.getShows(theatre, date, movie);
    }
    public Set<Movie> getMovies(City city, LocalDate date) {
        return theatreService.getMovies(city, date);
    }
    
}
