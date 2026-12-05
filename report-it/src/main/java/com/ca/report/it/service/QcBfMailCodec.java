package com.ca.report.it.service;

import java.io.*;
import java.net.URLDecoder;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** Bounded MIME preservation only. Text is shown literally, HTML is never rendered, archives never opened. */
public final class QcBfMailCodec {
    public static final int MAX_RAW_BYTES=20*1024*1024;
    private static final int MAX_PARTS=80,MAX_DEPTH=10,MAX_TEXT=100_000;
    private static final Pattern WORD=Pattern.compile("=\\?([^?]+)\\?([bBqQ])\\?([^?]*)\\?=");
    public record Attachment(String fileName,String mimeType,byte[] bytes,String sha256){}
    public record Mail(String subject,String messageId,String plainText,List<Attachment> attachments){}
    private QcBfMailCodec(){}
    public static Map<String,String> headers(byte[] eml) {
        String whole=new String(eml,StandardCharsets.ISO_8859_1);int at=whole.indexOf("\r\n\r\n");if(at<0)at=whole.indexOf("\n\n");
        String head=at<0?whole:whole.substring(0,at);if(head.length()>65536)throw invalid("邮件头过大");
        head=head.replaceAll("\\r?\\n[ \\t]+"," ");Map<String,String> values=new LinkedHashMap<>();
        for(String line:head.split("\\r?\\n")){int colon=line.indexOf(':');if(colon>0){String key=line.substring(0,colon).toLowerCase(Locale.ROOT).trim();if(values.putIfAbsent(key,line.substring(colon+1).trim())!=null && Set.of("subject","message-id","content-type","content-transfer-encoding").contains(key))throw invalid("邮件关键头重复");}}
        return values;
    }
    public static String subject(byte[] headers){return decodeHeader(headers(headers).getOrDefault("subject",""));}
    public static Mail parse(byte[] eml) {
        if(eml==null || eml.length==0 || eml.length>MAX_RAW_BYTES)throw invalid("原邮件须在20MB以内");
        var head=headers(eml);String subject=decodeHeader(head.getOrDefault("subject",""));if(subject.length()>500)throw invalid("主题过长");
        var files=new ArrayList<Attachment>();var text=new StringBuilder();int[] count={0},total={0};walk(eml,0,files,text,count,total);
        return new Mail(subject,head.getOrDefault("message-id",""),text.toString(),List.copyOf(files));
    }
    private static void walk(byte[] source,int depth,List<Attachment> files,StringBuilder text,int[] count,int[] total) {
        if(depth>MAX_DEPTH || ++count[0]>MAX_PARTS)throw invalid("邮件层级或分段过多");
        String raw=new String(source,StandardCharsets.ISO_8859_1);int cut=raw.indexOf("\r\n\r\n"),gap=4;if(cut<0){cut=raw.indexOf("\n\n");gap=2;}if(cut<0)throw invalid("邮件分段不完整");
        var head=headers(source);String type=head.getOrDefault("content-type","text/plain");String mime=type.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        byte[] body=raw.substring(cut+gap).getBytes(StandardCharsets.ISO_8859_1);
        if(mime.startsWith("multipart/")) {
            String boundary=parameter(type,"boundary");if(boundary==null || boundary.length()>200 || boundary.contains("\r") || boundary.contains("\n"))throw invalid("邮件分段边界无效");
            String bodyText=new String(body,StandardCharsets.ISO_8859_1);
            Pattern marker=Pattern.compile("(?m)^--"+Pattern.quote(boundary)+"(--)?[ \\t]*\\r?$");Matcher m=marker.matcher(bodyText);int previous=-1;boolean ended=false;
            while(m.find()){if(previous>=0){int end=m.start();String segment=bodyText.substring(previous,end).replaceFirst("\\r?\\n$","");walk(segment.getBytes(StandardCharsets.ISO_8859_1),depth+1,files,text,count,total);}if(m.group(1)!=null){ended=true;break;}previous=m.end();if(previous<body.length && body[previous]=='\n')previous++;}
            if(!ended)throw invalid("邮件分段缺少结束边界");return;
        }
        String encoding=head.getOrDefault("content-transfer-encoding","7bit").toLowerCase(Locale.ROOT).trim();byte[] decoded;
        try{decoded=switch(encoding){case "base64"->Base64.getMimeDecoder().decode(body);case "quoted-printable"->quoted(body,false);case "7bit","8bit","binary"->body;default->throw invalid("邮件传输编码不支持");};}catch(IllegalArgumentException e){throw invalid("邮件分段编码错误");}
        total[0]+=decoded.length;if(total[0]>MAX_RAW_BYTES)throw invalid("邮件全部分段解码合计超过20MB，保留原邮件不自动拆分");
        String disposition=head.getOrDefault("content-disposition","");String filename=parameter(disposition,"filename");if(filename==null)filename=parameter(type,"name");
        boolean attached=filename!=null || disposition.toLowerCase(Locale.ROOT).startsWith("attachment") || !Set.of("text/plain","text/html").contains(mime);
        if(attached) {
            filename=safeName(filename==null?"邮件附件-"+count[0]:decodeHeader(filename));if(mime.length()>180)mime="application/octet-stream";
            files.add(new Attachment(filename,mime,decoded,hash(decoded)));
        }else if("text/plain".equals(mime) && text.length()<MAX_TEXT){String charset=parameter(type,"charset");String value=new String(decoded,charset(charset));if(text.length()>0)text.append('\n');text.append(value,0,Math.min(value.length(),MAX_TEXT-text.length()));}
        else if("text/html".equals(mime) && text.length()==0){text.append("本邮件包含HTML正文；系统不执行HTML，请下载原邮件查看。");}
    }
    public static String safeName(String value) {
        String safe=value.replace('\\','/');safe=safe.substring(safe.lastIndexOf('/')+1).replaceAll("[\\p{Cntrl}]","").trim();
        if(safe.isBlank() || safe.equals(".") || safe.equals(".."))safe="邮件附件";
        return safe.length()>180?safe.substring(0,180):safe;
    }
    private static Charset charset(String name){try{return name==null?StandardCharsets.UTF_8:Charset.forName(name);}catch(Exception e){throw invalid("邮件字符集不支持");}}
    public static String decodeHeader(String value) {
        value=value.replaceAll("(\\?=)[ \\t]+(=\\?)","$1$2");
        if(value.chars().anyMatch(c->c>=128) && value.chars().allMatch(c->c<=255)){
            try{value=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(value.getBytes(StandardCharsets.ISO_8859_1))).toString();}catch(CharacterCodingException ignored){}
        }
        var matcher=WORD.matcher(value);var result=new StringBuffer();while(matcher.find()) {
            byte[] bytes;try{bytes=matcher.group(2).equalsIgnoreCase("b")?Base64.getDecoder().decode(matcher.group(3)):quoted(matcher.group(3).getBytes(StandardCharsets.ISO_8859_1),true);}catch(Exception e){throw invalid("邮件主题编码错误");}
            matcher.appendReplacement(result,Matcher.quoteReplacement(new String(bytes,charset(matcher.group(1)))));
        }matcher.appendTail(result);return result.toString().replaceAll("[\\r\\n]","");
    }
    private static byte[] quoted(byte[] source,boolean header) {
        var result=new ByteArrayOutputStream();for(int i=0;i<source.length;i++){int value=source[i]&255;if(header && value=='_'){result.write(' ');continue;}if(value=='='){
            if(i+1<source.length && source[i+1]=='\n'){i++;continue;}if(i+2<source.length && source[i+1]=='\r' && source[i+2]=='\n'){i+=2;continue;}
            if(i+2>=source.length)throw invalid("邮件quoted-printable不完整");int a=Character.digit((char)source[++i],16),b=Character.digit((char)source[++i],16);if(a<0||b<0)throw invalid("邮件quoted-printable错误");result.write(a*16+b);
        }else result.write(value);}return result.toByteArray();
    }
    private static String parameter(String header,String key) {
        // Single extended RFC2231 filename parameters are accepted; segmented ones are retained in EML only.
        var extended=Pattern.compile("(?i)(?:^|;)\\s*"+Pattern.quote(key)+"\\*=([^;]+)").matcher(header);
        if(extended.find()){String value=extended.group(1).trim().replaceAll("^\"|\"$","");int a=value.indexOf('\''),b=value.indexOf('\'',a+1);if(a>0 && b>a){String encoded=value.substring(b+1).replace("+","%2B");try{return URLDecoder.decode(encoded,charset(value.substring(0,a)));}catch(Exception e){throw invalid("邮件附件文件名编码错误");}}}
        var plain=Pattern.compile("(?i)(?:^|;)\\s*"+Pattern.quote(key)+"\\s*=\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|([^;]+))").matcher(header);
        if(!plain.find())return null;return plain.group(1)!=null?plain.group(1).replace("\\\"","\""):plain.group(2).trim();
    }
    public static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(Exception e){throw new IllegalStateException(e);}}
    private static IllegalArgumentException invalid(String text){return new IllegalArgumentException(text);}
}
