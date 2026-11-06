package com.example.chat.knowledge;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;

/** Deterministic, Unicode-safe text preprocessing. Chunk sizes are code points, not tokens. */
public final class DocumentImporter {
    /**
     * 分块参数记录：块大小、重叠长度、计量单位和清洗版本，便于复现导入。
     */
    public record Parameters(int chunkSize, int overlap, String unit, String cleaningVersion) {}
    /**
     * 清洗后的单条 FAQ，包含稳定编号、问题和答案。
     */
    public record Faq(String id, String question, String answer) {}
    /**
     * 知识片段：记录所属 FAQ、序号、文本位置及来源，供向量化和引用使用。
     */
    public record Chunk(String id, String faqId, int index, int start, int end,
                        String question, String text, String source) {}
    /**
     * 文档导入报告：包含文档标识、分块参数、统计信息以及生成的 FAQ 和片段。
     */
    public record Report(String documentId, String source, Parameters parameters,
                         int faqCount, int chunkCount, int redactions, List<Faq> faqs, List<Chunk> chunks) {}
    private final int size, overlap;
    public DocumentImporter(int size, int overlap) {
        if (size < 100 || size > 4000 || overlap < 0 || overlap >= size)
            throw new IllegalArgumentException("chunk-size 必须为 100–4000，overlap 必须满足 0 <= overlap < chunk-size");
        this.size=size; this.overlap=overlap;
    }
    private static final List<Pattern> SECRETS=List.of(
        Pattern.compile("(?i)\\bsk-[A-Za-z0-9_-]{8,}"),
        Pattern.compile("(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}"),
        Pattern.compile("(?<![0-9])1[3-9][0-9]{9}(?![0-9])"),
        Pattern.compile("(?<![0-9])[1-9][0-9]{16}[0-9Xx](?![0-9])")
    );
    /**
     * 解析文档内容，完成清洗、敏感内容替换、FAQ 提取和重叠分块。
     */
    public Report parse(String filename, String input) {
        String source=filename.replace('\\','/');
        source=source.substring(source.lastIndexOf('/')+1);
        if (!(source.toLowerCase(Locale.ROOT).endsWith(".md") || source.toLowerCase(Locale.ROOT).endsWith(".txt")))
            throw new IllegalArgumentException("仅支持 Markdown (.md) 和 TXT (.txt)");
        if (input.indexOf('\0')>=0) throw new IllegalArgumentException("不支持二进制内容");
        String text=input.replace("\uFEFF","").replace("\r\n","\n").replace('\r','\n');
        text=text.replaceAll("(?is)<script\\b[^>]*>.*?</script>","")
                .replaceAll("(?s)<!--.*?-->","")
                .replaceAll("!\\[([^]]*)]\\([^)]*\\)","$1")
                .replaceAll("\\[([^]]+)]\\([^)]*\\)","$1")
                .replaceAll("<[^>]+>","")
                .replaceAll("(?m)^[ \\t]*```[^\n]*$","")
                .replaceAll("(?m)[ \\t]+$","")
                .replaceAll("\n{3,}","\n\n").strip();
        int count=0;
        for(Pattern pattern:SECRETS) {
            var matcher=pattern.matcher(text);
            while(matcher.find()) count++;
            text=pattern.matcher(text).replaceAll("[已脱敏]");
            source=pattern.matcher(source).replaceAll("[已脱敏]");
        }
        if(text.isBlank()) throw new IllegalArgumentException("文档清洗后为空");
        String docId=hash(source+"\n"+text);
        List<Faq> faqs=new ArrayList<>();
        String question=null;
        StringBuilder answer=new StringBuilder();
        boolean structured=false;
        for(String line:text.split("\n",-1)) {
            String q=null;
            if(line.matches("^(Q|问|问题)[:：].*")) q=line.replaceFirst("^(Q|问|问题)[:：]\\s*","");
            else if(line.matches("^#{2,6}\\s+.*")) q=line.replaceFirst("^#{2,6}\\s+","");
            if(q!=null) {
                structured=true;
                if(question!=null) addFaq(faqs,docId,question,answer.toString());
                question=q.strip();answer.setLength(0);
            } else if(question!=null) {
                answer.append(line.replaceFirst("^(A|答|答案)[:：]\\s*","")).append('\n');
            }
        }
        if(question!=null) addFaq(faqs,docId,question,answer.toString());
        if(!structured) addFaq(faqs,docId,source,text);
        List<Chunk> chunks=new ArrayList<>();
        for(Faq faq:faqs) {
            int[] points=faq.answer().codePoints().toArray();
            for(int start=0,index=0;start<points.length;index++) {
                int end=Math.min(start+size,points.length);
                if(end<points.length) {
                    int lower=start+Math.max(size*3/4,overlap+1);
                    for(int j=end-1;j>=lower;j--) {
                        if(points[j]=='\n' || points[j]=='。' || points[j]=='！' || points[j]=='？') {
                            end=j+1;break;
                        }
                    }
                }
                String content=new String(points,start,end-start);
                chunks.add(new Chunk(hash(faq.id()+":"+size+":"+overlap+":"+index),faq.id(),index,start,end,
                        faq.question(),content,source));
                if(end==points.length) break;
                start=end-overlap;
            }
        }
        return new Report(docId,source,new Parameters(size,overlap,"unicode_code_points","v1"),
                faqs.size(),chunks.size(),count,List.copyOf(faqs),List.copyOf(chunks));
    }
    private void addFaq(List<Faq> faqs,String docId,String question,String answer) {
        if(question.isBlank() || answer.isBlank())
            throw new IllegalArgumentException("存在问题或答案为空的 FAQ，请检查 Q/A 或 Markdown 标题格式");
        faqs.add(new Faq(hash(docId+":"+faqs.size()),question,answer.strip()));
    }
    private static String hash(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
}
