package BookMyShow.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import BookMyShow.Entities.Movie;
import BookMyShow.Entities.Show;
import BookMyShow.Entities.Theatre;
import BookMyShow.Enum.City;

public class TheatreService {
    private final Map<City, List<Theatre>> cityTheatres = new HashMap<>();

    public void addTheatre(Theatre t) {
        cityTheatres
            .computeIfAbsent(t.getCity(), c -> new ArrayList<>()) 
            .add(t);
    }

    public Set<Movie> getMovies(City city, LocalDate date) {
        return cityTheatres
            .getOrDefault(city, new ArrayList<>())
            .stream()
            .flatMap(t -> t.getScreens().stream())
            .flatMap(s -> s.getShows(date).stream())
            .map(s -> s.getMovie())
            .distinct()
            .collect(Collectors.toSet());
    }

    public List<Theatre> getTheatres(City city, Movie movie, LocalDate date) {
        List<Theatre> theatres = cityTheatres.getOrDefault(city, new ArrayList<>());

        return theatres.stream()
        .filter(t -> getShows(t, date, movie).size() > 0)
        .toList();
    }

    public List<Show> getShows(Theatre theatre, LocalDate date, Movie movie) {
        return theatre
            .getScreens()
            .stream()
            .flatMap(s -> s.getShows(date).stream())
            .filter(s -> s.getMovie().equals(movie))
            .collect(Collectors.toList());
    }
}
