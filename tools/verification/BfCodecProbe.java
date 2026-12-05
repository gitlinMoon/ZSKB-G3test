import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.service.QcBfMailCodec;
import com.ca.report.it.service.QcBfService;

/** Pure wire/MIME fixtures; no account, network or database access. */
public class BfCodecProbe {
    static final List<Map<String,Object>> checks=new ArrayList<>();
    static final String TITLE="【顾连IT合规】-CA011-BF-202601-月度";
    static void check(String name,boolean pass){checks.add(Map.of("check",name,"passed",pass));if(!pass)throw new AssertionError(name);System.out.println("PASS "+name);}
    static boolean rejects(Runnable run){try{run.run();return false;}catch(IllegalArgumentException e){return true;}}
    static byte[] raw(String text){return text.getBytes(StandardCharsets.UTF_8);}
    static String encoded(String value){return "=?UTF-8?B?"+Base64.getEncoder().encodeToString(raw(value))+"?=";}
    static String textMail(String subject){return "Subject: "+subject+"\r\nMessage-ID: <fixture-1@example.invalid>\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n业务正文<script>doNotExecute()</script>";}
    public static void main(String[] args)throws Exception {
        try {
            check("BF-C01 RFC2047 encoded Chinese subject decodes exactly",QcBfMailCodec.subject(raw(textMail(encoded(TITLE)))).equals(TITLE));
            check("BF-C02 native UTF8 subject decodes exactly",QcBfMailCodec.subject(raw(textMail(TITLE))).equals(TITLE));
            String split=encoded("【顾连IT合规】-CA011-")+" \r\n\t"+encoded("BF-202601-月度");
            check("BF-C03 folded adjacent encoded words preserve exact title without invented spaces",QcBfMailCodec.subject(raw(textMail(split))).equals(TITLE));
            var plain=QcBfMailCodec.parse(raw(textMail(encoded(TITLE))));
            check("BF-C04 plain text preserves hostile text literally without HTML interpretation",plain.plainText().contains("<script>doNotExecute()</script>")&&plain.attachments().isEmpty());
            String multipart="Subject: "+encoded(TITLE)+"\r\nContent-Type: multipart/mixed; boundary=fixture\r\n\r\n--fixture\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n正文\r\n--fixture\r\nContent-Type: application/pdf; name=\"ignored.pdf\"\r\nContent-Disposition: attachment; filename*=UTF-8''%E8%AF%81%E6%98%8E.pdf\r\nContent-Transfer-Encoding: base64\r\n\r\nJVBERi0xLjQK\r\n--fixture--\r\n";
            var mime=QcBfMailCodec.parse(raw(multipart));
            check("BF-C05 MIME original file bytes are decoded and hashed without content scoring",mime.attachments().size()==1&&mime.attachments().get(0).fileName().equals("证明.pdf")&&new String(mime.attachments().get(0).bytes(),StandardCharsets.US_ASCII).equals("%PDF-1.4\n")&&mime.attachments().get(0).sha256().equals(QcBfMailCodec.hash("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII))));
            String quoted="Subject: "+encoded(TITLE)+"\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\n=E6=B5=8B=E8=AF=95=\r\n=30";
            check("BF-C06 quoted printable soft wrap and UTF8 decode reliably",QcBfMailCodec.parse(raw(quoted)).plainText().equals("测试0"));
            check("BF-C07 attachment paths and control characters become a filename only",QcBfMailCodec.safeName("../../x\\report\n.pdf").equals("report.pdf"));
            check("BF-C08 empty and traversal-only names cannot create filesystem paths",!QcBfMailCodec.safeName("..").equals("..")&&!QcBfMailCodec.safeName("/").isBlank());
            String html="Subject: "+encoded(TITLE)+"\r\nContent-Type: text/html; charset=UTF-8\r\n\r\n<script>injected()</script>";
            check("BF-C09 HTML-only message gives a literal original-download explanation",!QcBfMailCodec.parse(raw(html)).plainText().contains("<script>")&&QcBfMailCodec.parse(raw(html)).plainText().contains("HTML"));
            check("BF-C10 missing final MIME boundary is rejected rather than accepted as complete evidence",rejects(()->QcBfMailCodec.parse(raw(multipart.replace("--fixture--\r\n","")))));
            check("BF-C11 repeated critical subject headers cannot smuggle a second title",rejects(()->QcBfMailCodec.subject(raw("Subject: "+encoded(TITLE)+"\r\nSubject: other\r\n\r\nx"))));
            check("BF-C12 raw messages beyond configured cap fail before parsing",rejects(()->QcBfMailCodec.parse(new byte[QcBfMailCodec.MAX_RAW_BYTES+1])));
            check("BF-C13 invalid quoted printable never becomes fake zero-byte evidence",rejects(()->QcBfMailCodec.parse(raw(quoted.replace("=E6","=ZZ")))));
            check("BF-C14 malformed transfer encoding is rejected",rejects(()->QcBfMailCodec.parse(raw(textMail(encoded(TITLE)).replace("Content-Type:","Content-Transfer-Encoding: unsupported\r\nContent-Type:")))));
            check("BF-C15 approved title requires exact item/month/type and no extra suffix",QcBfService.TITLE.matcher(TITLE).matches()&&!QcBfService.TITLE.matcher(TITLE+"额外").matches()&&!QcBfService.TITLE.matcher(TITLE.replace("202601","202611")).matches()&&!QcBfService.TITLE.matcher(TITLE.replace("-BF-","-MM-")).matches());
            String gb="Subject: "+encoded(TITLE)+"\r\nContent-Type: text/plain; charset=GB18030\r\nContent-Transfer-Encoding: base64\r\n\r\n"+Base64.getEncoder().encodeToString("归档证明".getBytes(java.nio.charset.Charset.forName("GB18030")));
            check("BF-C16 explicit Chinese body charset is respected",QcBfMailCodec.parse(raw(gb)).plainText().equals("归档证明"));
            var binary=QcBfMailCodec.parse(raw(multipart.replace("application/pdf","application/zip")));
            check("BF-C17 archives remain opaque original byte evidence and are never extracted",binary.attachments().size()==1&&binary.attachments().get(0).mimeType().equals("application/zip")&&binary.attachments().get(0).bytes().length==9);
            check("BF-C18 raw wire limit is twenty MiB including MIME attachment encoding",QcBfMailCodec.MAX_RAW_BYTES==20*1024*1024);
            byte[] exact=Arrays.copyOf(raw(textMail(encoded(TITLE))),QcBfMailCodec.MAX_RAW_BYTES);
            check("BF-C19 exact twenty-MiB original parses with bounded display text",QcBfMailCodec.parse(exact).subject().equals(TITLE)&&QcBfMailCodec.parse(exact).plainText().length()<=100000);
        }finally{Files.writeString(Path.of(".local/bf-codec-results-20261205.json"),JSONObject.of("checks",checks,"networkRead",false,"databaseWrites",false).toJSONString(JSONWriter.Feature.PrettyFormat));}
        System.out.println("SUMMARY "+checks.size()+" BF MIME/subject checks passed; no network/database access");
    }
}
