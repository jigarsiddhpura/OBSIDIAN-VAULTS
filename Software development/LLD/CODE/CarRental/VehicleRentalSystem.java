import java.util.ArrayList;
import java.util.List;

/*
we can also create, StoreManager class which takes
Care of managing List of Stores, and this VehicleRentalSystem has StoreManager

similarly we can also create UserManager, which takes
care of managing list of Users, and this VehicleRentalSystem has UserManager

for now for simplicity i am putting list of stores and list of Users in VehicleRentalSystem class.
 */

public class VehicleRentalSystem {
    List<Store> stores = new ArrayList<>();
    List<User> users = new ArrayList<>();

    public void addStore(Store store) {
        stores.add(store);
    }

    public void addUser(User user) {
        users.add(user);
    }

    
    public Store getStore(int storeId) throws Exception {
        return stores.stream()
                .filter(store -> store.getStoreId() == storeId)
                .findFirst() //findFirst() is needed because stores is a List, not a map.
                .orElseThrow(() -> new Exception("Store not found"));
    }

    public User getUser(int userId) throws Exception {
        return users.stream()
                .filter(user -> user.getUserId() == userId)
                .findFirst()
                .orElseThrow(() -> new Exception("User not found"));
    }

    public void removeStore(int storeId) throws Exception {
        Store store = getStore(storeId);
        stores.remove(store);
    }

    public void removeUser(int userId) throws Exception {
        User user = getUser(userId);
        users.remove(user);
    }

}
