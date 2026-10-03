package BookMyShow.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import BookMyShow.Entities.Booking;
import BookMyShow.Entities.Payment;
import BookMyShow.Entities.Show;
import BookMyShow.Entities.User;
import BookMyShow.Enum.PaymentStatus;

public class BookingService {
    private final Map<UUID, Booking> bookings = new HashMap<>();

    public Booking createBooking(User user, Show show, List<Integer> seats) {

        if (!show.lockSeats(seats)) {
            throw new RuntimeException("Seats are not available");
        }

        //simulated payment flow here, we can invoke Pay method of Payment Controller
        Payment payment = new Payment(PaymentStatus.SUCCESS);

        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            Booking booking = new Booking(user, show, seats, payment);
            bookings.put(booking.getBookingId(), booking);
            return booking;
        } else {
            show.cancelSeats(seats);
            throw new RuntimeException("Payment failed");
        }
    }

    public Booking getBooking(UUID bookingId) {
        return bookings.get(bookingId);
    }
    
    public List<Booking> getBookingsForUser(User u) {
        return bookings.values().stream().filter(b -> b.getUser().equals(u)).toList();
    }

}
