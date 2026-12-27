package tests.sim;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;

/** Local practice only. No filesystem API, robot connection, credentials or remote assets. */
public final class Desktop {
    private final HttpServer server;
    private final String host,origin;
    private final Map<String,Long> files;
    private final LiveLab.Cursor lane=new LiveLab.Cursor();

    private static Map<String,Long> manifest() throws IOException {
        Map<String,Long> files=new LinkedHashMap<>();
        try (BufferedReader lines=new BufferedReader(new InputStreamReader(asset("files.txt"),StandardCharsets.US_ASCII))) {
            String line;
            while ((line=lines.readLine())!=null) {
                if (!line.matches("[0-9a-f]{8} .+")) throw new IOException("invalid manifest row");
                String name=line.substring(9);
                if (!name.matches("[a-z0-9_-]+\\.(js|html|css|svg|woff2)")
                        && !name.equals("charuco-a4.pdf") && !name.equals("t5-field.pdf"))
                    throw new IOException("asset manifest");
                if (files.put(name,Long.parseLong(line.substring(0,8),16))!=null)
                    throw new IOException("duplicate resource");
            }
        }
        for (String required:new String[]{"index.html","boot.js","scout-data.js","examples.js","crew-demo.js",
                "live-demo.js","black.js","black-panel.js","t5-field.pdf","charuco-a4.pdf"})
            if (!files.containsKey(required)) throw new IOException("missing "+required);
        return files;
    }
    private Desktop() throws IOException {
        files=manifest();
        server=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),0),8);
        host="127.0.0.1:"+server.getAddress().getPort();
        origin="http://"+host;
        server.createContext("/",this::handle);
    }
    private static InputStream asset(String path) throws IOException {
        InputStream in=Desktop.class.getResourceAsStream("/board/"+path);
        if (in==null) throw new IOException("missing simulator asset "+path);
        return in;
    }
    private static byte[] data(String path) throws IOException {
        try (InputStream in=asset(path); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[16384]; int n;
            while ((n=in.read(buffer))!=-1) out.write(buffer,0,n);
            if (path.equals("index.html")) return new String(out.toByteArray(),StandardCharsets.UTF_8)
                .replace("data-engine=\"offline\"","data-engine=\"desktop\"").getBytes(StandardCharsets.UTF_8);
            return out.toByteArray();
        }
    }
    private static String mime(String path) {
        if (path.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (path.endsWith(".css")) return "text/css; charset=utf-8";
        if (path.endsWith(".svg")) return "image/svg+xml";
        if (path.endsWith(".woff2")) return "font/woff2";
        if (path.endsWith(".pdf")) return "application/pdf";
        return "text/html; charset=utf-8";
    }
    private static void reply(HttpExchange e,int code,String mime,byte[] data) throws IOException {
        Headers response=e.getResponseHeaders();
        response.set("Content-Type",mime);
        response.set("Cache-Control","no-store");
        response.set("X-Content-Type-Options","nosniff");
        response.set("Referrer-Policy","no-referrer");
        response.set("Cross-Origin-Resource-Policy","same-origin");
        response.set("Content-Security-Policy","default-src 'self'; img-src 'self' data: blob:; "
            +"style-src 'self' 'unsafe-inline'; connect-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'");
        e.sendResponseHeaders(code,data.length);
        try (OutputStream body=e.getResponseBody()) { body.write(data); }
    }
    private static void text(HttpExchange e,int code,String message) throws IOException {
        reply(e,code,"text/plain; charset=utf-8",message.getBytes(StandardCharsets.UTF_8));
    }
    private void practice(HttpExchange e,String path) throws IOException {
        boolean csv=path.endsWith("/csv"),drill=path.startsWith("/api/drill");
        Headers h=e.getRequestHeaders();
        if (!"POST".equals(e.getRequestMethod()) || !"yes".equals(h.getFirst("X-Temirobot-Practice"))
                || !origin.equals(h.getFirst("Origin")) || !"text/plain".equals(h.getFirst("Content-Type"))) {
            text(e,403,"Local practice only"); return;
        }
        try {
            int n=Integer.parseInt(h.getFirst("Content-Length"));
            if (n<3 || n>(drill ? LiveLab.BYTES : CrewLab.BYTES)) { text(e,413,"Practice history size"); return; }
            byte[] raw=new byte[n];
            try (InputStream in=e.getRequestBody()) {
                for (int pos=0;pos<n;) {
                    int read=in.read(raw,pos,n-pos);
                    if (read<=0) { text(e,400,"Incomplete history"); return; }
                    pos+=read;
                }
            }
            String code=new String(raw,StandardCharsets.US_ASCII);
            if (drill && !path.equals("/api/drill")) lane.close();
            String result=drill ? (path.equals("/api/drill") ? lane.frame(code) : LiveLab.review(code,csv)) :
                csv?CrewLab.export(code):CrewLab.render(code);
            reply(e,200,csv?"text/csv; charset=utf-8":"application/json; charset=utf-8",
                    result.getBytes(StandardCharsets.UTF_8));
        } catch (IllegalArgumentException bad) {
            text(e,400,"Invalid practice history");
        } catch (RuntimeException|AssertionError bug) {
            bug.printStackTrace(System.err);
            text(e,500,"Practice invariant failed");
        }
    }
    private void handle(HttpExchange e) throws IOException {
        try {
            Headers h=e.getRequestHeaders();
            String path=e.getRequestURI().getRawPath();
            if (!e.getRemoteAddress().getAddress().isLoopbackAddress() || !host.equals(h.getFirst("Host"))
                    || (h.containsKey("Origin") && !origin.equals(h.getFirst("Origin")))) {
                text(e,403,"Local simulator only"); return;
            }
            if (path.length()>160 || e.getRequestURI().getRawQuery()!=null) { text(e,400,"Bad request"); return; }
            if (path.equals("/api/stop") && e.getRequestMethod().equals("POST")
                    && "yes".equals(h.getFirst("X-Temirobot-Stop")) && origin.equals(h.getFirst("Origin"))) {
                lane.close();
                text(e,200,"Stopped");
                Thread exit=new Thread(()->server.stop(1),"temirobot-exit");
                exit.setDaemon(false); exit.start(); return;
            }
            if (path.equals("/api/crew") || path.equals("/api/crew/csv") || path.equals("/api/drill")
                    || path.equals("/api/drill/review") || path.equals("/api/drill/csv")) {
                practice(e,path); return;
            }
            if (!e.getRequestMethod().equals("GET")) { text(e,405,"GET only"); return; }
            if (path.startsWith("/api/run/")) {
                try {
                    Scenario s=ReplayCli.parse(path.substring(9).split("/",-1));
                    reply(e,200,"application/json; charset=utf-8",Trace.generate(s).getBytes(StandardCharsets.UTF_8));
                } catch (IllegalArgumentException bad) {
                    text(e,400,"Invalid scenario");
                } catch (RuntimeException|AssertionError bug) {
                    System.err.println("Simulation failed for "+path);
                    bug.printStackTrace(System.err);
                    text(e,500,"Model invariant failed");
                }
                return;
            }
            String name=path.equals("/")?"index.html":path.substring(1);
            if (files.containsKey(name)) reply(e,200,mime(name),data(name));
            else text(e,404,"Not found");
        } finally { e.close(); }
    }
    /** Quick offline rehearsal after copying the kit. No listener, browser, file writes or devices. */
    private static void selfCheck() throws IOException {
        Map<String,Long> all=manifest();
        byte[] buffer=new byte[16384];
        for (Map.Entry<String,Long> entry:all.entrySet()) {
            CRC32 crc=new CRC32();
            try (InputStream in=asset(entry.getKey())) {
                int n;
                while ((n=in.read(buffer))!=-1) crc.update(buffer,0,n);
            }
            if (crc.getValue()!=entry.getValue()) throw new IOException("damaged resource "+entry.getKey());
        }
        String html=new String(data("index.html"),StandardCharsets.UTF_8);
        if (!html.contains("data-engine=\"desktop\"")) throw new IOException("desktop mode not available");
        Scenario test=ReplayCli.parse("27000000 RED QUALIFICATION BALANCED BASE NONE".split(" "));
        String match=Trace.generate(test);
        String duo=LiveLab.review(LiveLabTest.EXAMPLE,true);
        if (!match.contains("\"frames\":[[0,") || !match.contains("[158000,[[")
                || !duo.contains(",CLOSED,") || !duo.contains("SIM_LIVE_"))
            throw new IOException("practice exercise incomplete");
        System.out.println("Temirobot PASS | files="+all.size()+" | match=158s | Duo=CLOSED");
    }
    public static void main(String[] args) throws IOException {
        if (args.length>1 || (args.length==1 && !args[0].equals("--open") && !args[0].equals("--no-open")
                && !args[0].equals("--check"))) throw new IllegalArgumentException("Use --open, --no-open or --check");
        if (args.length==1 && args[0].equals("--check")) { selfCheck(); return; }
        Desktop app=new Desktop();
        app.server.start();
        String link=app.origin+"/";
        System.out.println("Temirobot BIOBUZZ   "+link);
        System.out.println("Local practice simulator. Stop with Ctrl+C or the exit button.");
        if (args.length==0 || args[0].equals("--open")) {
            try {
                if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().browse(URI.create(link));
            } catch (RuntimeException|IOException unavailable) {
                System.out.println("Open the link above in your browser.");
            }
        }
    }
}
