import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.time.*;
import com.alibaba.fastjson2.*;
import com.ca.report.it.service.*;
/** Explicit real TLS/readonly mailbox check. Never logs private subjects, mail bodies or credentials. */
public class BfMailboxReadProbe {
    public static void main(String[] args)throws Exception {
        var props=new Properties();String raw=Files.readString(Path.of(".local/mail-credentials.properties"),StandardCharsets.UTF_8);
        if(raw.startsWith("\uFEFF"))raw=raw.substring(1);props.load(new java.io.StringReader(raw));
        int examined=0,matched=0,originals=0;boolean success=false;
        try(var client=new QcBfImapClient(props.getProperty("qc.mail.host","imap.qq.com").trim(),Integer.parseInt(props.getProperty("qc.mail.port","993")),
            props.getProperty("qc.mail.username").trim(),props.getProperty("qc.mail.auth-code").trim(),props.getProperty("qc.mail.folder","INBOX").trim())) {
            var ids=client.searchAfter(0,LocalDate.of(2026,2,1));
            for(long uid:ids.subList(0,Math.min(50,ids.size()))) {
                var metadata=client.metadata(uid);examined++;
                String subject;try{subject=QcBfMailCodec.subject(metadata.headers());}catch(IllegalArgumentException e){continue;}
                if(QcBfService.TITLE.matcher(subject).matches()) {
                    matched++;if(metadata.size()<=QcBfMailCodec.MAX_RAW_BYTES){byte[] bytes=client.raw(uid);if(bytes.length==metadata.size())originals++;}
                }
            }success=true;
        } catch(Exception e) {
            Files.writeString(Path.of(".local/bf-real-mailbox-results-20261205.json"),JSONObject.of("success",false,"failureClass",e.getClass().getSimpleName(),"mailboxMutated",false,"privateContentPrinted",false).toJSONString());
            throw new IllegalStateException("Readonly mailbox verification failed; credentials and private content omitted");
        }
        var result=JSONObject.of("success",success,"headersExamined",examined,"matchingSubjects",matched,"originalsRead",originals,
            "headerLimit",50,"earliestDate","2026-02-01","databaseWrites",false,"mailboxMutated",false,"privateContentPrinted",false,
            "realBusinessMailAvailable",matched>0);
        Files.writeString(Path.of(".local/bf-real-mailbox-results-20261205.json"),result.toJSONString(JSONWriter.Feature.PrettyFormat));
        System.out.println(result.toJSONString());
    }
}
