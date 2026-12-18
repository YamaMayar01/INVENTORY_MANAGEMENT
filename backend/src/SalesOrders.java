package com.inventory;

import java.sql.*;
import java.util.*;

class SalesOrders {
    static Object run(Connection db,Server.User user,String action,Map<String,String> data) throws SQLException {
        return Orders.run(db,user,"SALE",action,data);
    }
}
