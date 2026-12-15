package com.inventory;

import java.sql.*;
import java.util.*;

class PurchaseOrders {
    static Object run(Connection db,Server.User user,String action,Map<String,String> data) throws SQLException {
        return Orders.run(db,user,"PURCHASE",action,data);
    }
}
