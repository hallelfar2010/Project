import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class MainServer {

    // המשתמשים המחוברים: קוד חיבור -> אימייל
    static HashMap<String, String> connectedUsers = new HashMap<>();

    public static void main(String[] args) throws IOException {

        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);

        server.createContext("/add", new AddTransactionHandler());

        server.createContext("/list", new ListTransactionsHandler());

        server.createContext("/delete", new DeleteTransactionHandler());

        server.createContext("/addUser", new AddUserHandler());

        server.createContext("/login", new LoginHandler());

        server.start();

        System.out.println("The Budget Server is running on http://localhost:8080");
    }

    // מוריד תווים שיכולים לשבש את הקובץ או את הטבלה
    static String cleanText(String text) {
        return text.replace(",", " ").replace("\n", " ").replace("\r", " ").replace("<", " ");
    }

    // מחזיר את האימייל של המשתמש המחובר, או null אם הוא לא מחובר
    static String getConnectedEmail(String token) {
        return connectedUsers.get(token);
    }

    // מצפין את הסיסמה כדי שלא תישמר בקובץ כמו שהיא
    static String hashPassword(String password, String salt) throws IOException {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt.getBytes("UTF-8"), 100000, 256);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return Base64.getEncoder().encodeToString(factory.generateSecret(spec).getEncoded());
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    // מחפש משתמש בקובץ לפי האימייל
    static String[] findUser(String email) {
        try {
            FileReader fr = new FileReader("users_database.txt");
            BufferedReader br = new BufferedReader(fr);
            String line;
            String[] user = null;

            while ((line = br.readLine()) != null ) {
                String[] parts = line.split(",");
                if (parts.length == 5 && parts[1].equals(email)) {
                    user = parts;
                }
            }
            br.close();
            return user;
        } catch (IOException e) {
            return null;
        }
    }

    static void sendResponse(HttpExchange exchange, String response) throws IOException {
        exchange.sendResponseHeaders(200, response.getBytes("UTF-8").length);
        OutputStream os = exchange.getResponseBody();
        os.write(response.getBytes("UTF-8"));
        os.close();
    }

    static class AddTransactionHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {

            exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");

            InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), "utf-8");
            BufferedReader br = new BufferedReader(isr);

            String formData = br.readLine();

            String[] pairs = formData.split("&");

            String description = pairs[0].split("=")[1];
            String amount = pairs[1].split("=")[1];
            String type = pairs[2].split("=")[1];
            String token = pairs[4].split("=")[1];

            String userEmail = getConnectedEmail(token);
            if (userEmail == null) {
                sendResponse(exchange, "LOGIN");
                return;
            }

            String notes = "";
            if(pairs.length > 3) {
                String[] notesSplit = pairs[3].split("=");
                if(notesSplit.length > 1) {
                    notes = notesSplit[1];
                }
            }

            description = cleanText(URLDecoder.decode(description, "UTF-8"));
            type = cleanText(URLDecoder.decode(type, "UTF-8"));
            notes = cleanText(URLDecoder.decode(notes, "UTF-8"));

            FileWriter fw = new FileWriter("budget_database.txt", true);
            PrintWriter pw = new PrintWriter(fw);

            pw.println(userEmail + "," + description + "," + amount + "," + type + "," + notes);

            pw.close();

            String response = "OK";
            exchange.sendResponseHeaders(200, response.getBytes().length);
            OutputStream os = exchange.getResponseBody();
            os.write(response.getBytes());
            os.close();
        }
    }

    static class ListTransactionsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {

            exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
            exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=UTF-8");

            InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), "utf-8");
            BufferedReader bodyBr = new BufferedReader(isr);
            String formData = bodyBr.readLine();

            String userEmail = null;
            if (formData != null && formData.startsWith("token=")) {
                userEmail = getConnectedEmail(formData.substring(6));
            }

            if (userEmail == null) {
                sendResponse(exchange, "LOGIN");
                return;
            }

            String allData = "";
            try {
                FileReader fr = new FileReader("budget_database.txt");
                BufferedReader br = new BufferedReader(fr);
                String line;

                while ((line = br.readLine()) != null ) {
                    // רק פעולות של המשתמש המחובר, בלי האימייל שבתחילת השורה
                    if (line.startsWith(userEmail + ",")) {
                        allData += line.substring(userEmail.length() + 1) + "\n";
                    }
                }
                br.close();
            } catch (IOException e) {
                allData = "אין נתונים עדיין.";
            }

            exchange.sendResponseHeaders(200, allData.getBytes("UTF-8").length);
            OutputStream os = exchange.getResponseBody();
            os.write(allData.getBytes("UTF-8"));
            os.close();
        }
    }

    static class DeleteTransactionHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {

            exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");

            InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), "utf-8");
            BufferedReader br = new BufferedReader(isr);
            String formData = br.readLine();

            String[] pairs = formData.split("&");

            int indexToDelete = Integer.parseInt(pairs[0].split("=")[1]);
            String token = pairs[1].split("=")[1];

            String userEmail = getConnectedEmail(token);
            if (userEmail == null) {
                sendResponse(exchange, "LOGIN");
                return;
            }

            List<String> lines = new ArrayList<>();
            try {
                FileReader fr = new FileReader("budget_database.txt");
                BufferedReader fileBr = new BufferedReader(fr);
                String line;
                while ((line = fileBr.readLine()) != null) {
                    lines.add(line);
                }
                fileBr.close();
            } catch (IOException e) {}

            // סופר רק את השורות של המשתמש המחובר, כדי שלא ימחק פעולה של מישהו אחר
            int userIndex = 0;
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).startsWith(userEmail + ",")) {
                    if (userIndex == indexToDelete) {
                        lines.remove(i);
                        break;
                    }
                    userIndex++;
                }
            }

            FileWriter fw = new FileWriter("budget_database.txt", false);
            PrintWriter pw = new PrintWriter(fw);
            for (String s : lines) {
                pw.println(s);
            }
            pw.close();

            String response = "Deleted";
            exchange.sendResponseHeaders(200, response.getBytes().length);
            OutputStream os = exchange.getResponseBody();
            os.write(response.getBytes());
            os.close();
        }
    }

    static class AddUserHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {

            exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");

            InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), "utf-8");
            BufferedReader br = new BufferedReader(isr);

            String formData = br.readLine();

            String[] pairs = formData.split("&");

            String fullName = pairs[0].split("=")[1];
            String email = pairs[1].split("=")[1];
            String phone = pairs[2].split("=")[1];
            String password = pairs[3].split("=")[1];

            fullName = cleanText(URLDecoder.decode(fullName, "UTF-8"));
            email = cleanText(URLDecoder.decode(email, "UTF-8")).trim().toLowerCase();
            phone = cleanText(URLDecoder.decode(phone, "UTF-8"));
            password = URLDecoder.decode(password, "UTF-8");

            if (findUser(email) != null) {
                sendResponse(exchange, "EXISTS");
                return;
            }

            byte[] saltBytes = new byte[16];
            new SecureRandom().nextBytes(saltBytes);
            String salt = Base64.getEncoder().encodeToString(saltBytes);

            FileWriter fw = new FileWriter("users_database.txt", true);
            PrintWriter pw = new PrintWriter(fw);

            pw.println(fullName + "," + email + "," + phone + "," + salt + "," + hashPassword(password, salt));

            pw.close();

            String response = "OK";
            exchange.sendResponseHeaders(200, response.getBytes().length);
            OutputStream os = exchange.getResponseBody();
            os.write(response.getBytes());
            os.close();
        }
    }

    static class LoginHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {

            exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
            exchange.getResponseHeaders().add("Content-Type", "text/plain; charset=UTF-8");

            InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), "utf-8");
            BufferedReader br = new BufferedReader(isr);

            String formData = br.readLine();

            String[] pairs = formData.split("&");

            String email = pairs[0].split("=")[1];
            String password = pairs[1].split("=")[1];

            email = URLDecoder.decode(email, "UTF-8").trim().toLowerCase();
            password = URLDecoder.decode(password, "UTF-8");

            String[] user = findUser(email);

            if (user == null || !hashPassword(password, user[3]).equals(user[4])) {
                sendResponse(exchange, "ERROR");
                return;
            }

            // קוד חיבור אקראי שמזהה את המשתמש בכל פנייה לשרת
            String token = UUID.randomUUID().toString();
            connectedUsers.put(token, email);

            sendResponse(exchange, "OK," + token + "," + user[0]);
        }
    }
}
