package com.ca.report.it.service;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.*;

/** Small read-only IMAPS transport: EXAMINE and BODY.PEEK only, certificate/host verification required.
 * No debug output, SMTP, STORE, MOVE, DELETE, EXPUNGE or folder writes are implemented. */
public final class QcBfImapClient implements AutoCloseable {
    public record Metadata(long uid,Instant receivedAt,long size,byte[] headers){}
    private record Reply(List<String> lines,List<byte[]> literals){}
    private SSLSocket socket;private InputStream input;private OutputStream output;private int sequence;
    private long uidValidity;
    public QcBfImapClient(String host,int port,String username,String password,String folder)throws IOException {
        try {
            if(host==null||!host.matches("[A-Za-z0-9.-]{1,200}")||port<1||port>65535)throw new IOException("Invalid mail endpoint");
            socket=(SSLSocket)SSLSocketFactory.getDefault().createSocket();socket.connect(new InetSocketAddress(host,port),15000);socket.setSoTimeout(20000);
            SSLParameters options=socket.getSSLParameters();options.setEndpointIdentificationAlgorithm("HTTPS");socket.setSSLParameters(options);socket.startHandshake();
            input=new BufferedInputStream(socket.getInputStream());output=socket.getOutputStream();String greeting=line();if(!greeting.startsWith("* OK"))throw new IOException("Mail server greeting rejected");
            command("LOGIN "+quote(username)+" "+quote(password),0);Reply reply=command("EXAMINE "+quote(folder),0);
            for(String text:reply.lines()){Matcher matcher=Pattern.compile("\\[UIDVALIDITY (\\d+)\\]",Pattern.CASE_INSENSITIVE).matcher(text);if(matcher.find())uidValidity=Long.parseLong(matcher.group(1));}
            if(uidValidity<=0)throw new IOException("Mailbox did not identify UID validity");
        }catch(IOException|RuntimeException e){close();throw e;}
    }
    public long uidValidity(){return uidValidity;}
    public List<Long> searchAfter(long lastUid)throws IOException {
        return searchAfter(lastUid,null);
    }
    public List<Long> searchAfter(long lastUid,LocalDate earliest)throws IOException {
        if(lastUid<0 || lastUid==Long.MAX_VALUE)throw new IOException("Invalid cursor");
        String since=earliest==null?"":" SINCE "+earliest.format(DateTimeFormatter.ofPattern("d-MMM-uuuu",Locale.US));
        var reply=command("UID SEARCH UID "+(lastUid+1)+":*"+since,0);var result=new TreeSet<Long>();
        for(String text:reply.lines())if(text.startsWith("* SEARCH")){String rest=text.substring(8).trim();if(!rest.isBlank())for(String raw:rest.split(" +")){long value=Long.parseLong(raw);if(value>lastUid)result.add(value);if(result.size()>100_000)throw new IOException("Mailbox scan requires narrower source folder");}}
        return new ArrayList<>(result);
    }
    public Metadata metadata(long uid)throws IOException {
        requireUid(uid);Reply reply=command("UID FETCH "+uid+" (UID INTERNALDATE RFC822.SIZE BODY.PEEK[HEADER.FIELDS (SUBJECT MESSAGE-ID)])",65536);
        String envelope=String.join(" ",reply.lines());var date=Pattern.compile("INTERNALDATE \"([^\"]+)\"",Pattern.CASE_INSENSITIVE).matcher(envelope);var size=Pattern.compile("RFC822.SIZE (\\d+)",Pattern.CASE_INSENSITIVE).matcher(envelope);
        var identity=Pattern.compile("(?:\\(| )UID (\\d+)(?: |\\))",Pattern.CASE_INSENSITIVE).matcher(envelope);
        if(!date.find()||!size.find()||!identity.find()||Long.parseLong(identity.group(1))!=uid || reply.literals().size()!=1)throw new IOException("Incomplete mail metadata");
        Instant received=OffsetDateTime.parse(date.group(1).trim(),DateTimeFormatter.ofPattern("d-MMM-uuuu HH:mm:ss xx",Locale.US)).toInstant();
        return new Metadata(uid,received,Long.parseLong(size.group(1)),reply.literals().get(0));
    }
    public byte[] raw(long uid)throws IOException {
        requireUid(uid);Reply reply=command("UID FETCH "+uid+" (UID BODY.PEEK[])",QcBfMailCodec.MAX_RAW_BYTES);
        if(reply.literals().size()!=1)throw new IOException("Mail disappeared during scan");return reply.literals().get(0);
    }
    private Reply command(String operation,int maxLiteral)throws IOException {
        String tag="QC"+(++sequence);output.write((tag+" "+operation+"\r\n").getBytes(StandardCharsets.UTF_8));output.flush();
        var lines=new ArrayList<String>();var literals=new ArrayList<byte[]>();long characters=0;
        for(int i=0;i<100_000;i++) {
            String text=line();characters+=text.length();if(characters>2_000_000)throw new IOException("Mail response too large");
            lines.add(text);if(text.startsWith(tag+" ")){if(!text.startsWith(tag+" OK"))throw new IOException("Read-only mail command failed");return new Reply(lines,literals);}
            Matcher match=Pattern.compile("\\{(\\d+)\\}$").matcher(text);if(match.find()){
                long length=Long.parseLong(match.group(1));if(length<0||length>maxLiteral || !literals.isEmpty())throw new IOException("Mail literal exceeds configured limit");
                byte[] bytes=input.readNBytes((int)length);if(bytes.length!=length)throw new EOFException("Incomplete mail body");literals.add(bytes);
            }
            if(text.startsWith("* BYE"))throw new IOException("Mailbox closed");
        }throw new IOException("Too many mail response lines");
    }
    private String line()throws IOException {
        var bytes=new ByteArrayOutputStream();int previous=-1;
        for(int i=0;i<2_000_000;i++){int next=input.read();if(next<0)throw new EOFException("Mailbox disconnected");if(previous=='\r'&&next=='\n'){byte[] raw=bytes.toByteArray();return new String(raw,0,raw.length-1,StandardCharsets.ISO_8859_1);}bytes.write(next);previous=next;}
        throw new IOException("Mail line exceeds limit");
    }
    private static String quote(String text)throws IOException{if(text==null || text.length()>4096 || text.indexOf('\r')>=0 || text.indexOf('\n')>=0 || text.indexOf('\0')>=0)throw new IOException("Invalid mailbox configuration");return "\""+text.replace("\\","\\\\").replace("\"","\\\"")+"\"";}
    private static void requireUid(long uid)throws IOException{if(uid<=0)throw new IOException("Invalid message UID");}
    @Override public void close(){if(socket!=null)try{socket.close();}catch(IOException ignored){}}
}
