package com.example.chat.knowledge;

import com.example.chat.knowledge.vector.EmbeddingClient;
import com.example.chat.knowledge.vector.PgVectorRepository;
import com.example.chat.knowledge.vector.VectorSettings;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;

/**
 * FAQ 管理服务：以已保存的导入报告为事实来源，增删改后重新分块、向量化并替换同来源向量。
 * 当前向量表按 source 覆盖，因此同一来源应只保留一套正在使用的分块参数。
 */
public class FaqManagementService {
    public record Item(String documentId,int chunkSize,int overlap,String faqId,String source,String question,String answer) {}
    public record Page(List<Item> items,long total,int page,int size) {}
    private final Path directory;
    private final ObjectMapper mapper;
    private final EmbeddingClient embeddings;
    private final PgVectorRepository repository;
    private final VectorSettings settings;
    public FaqManagementService(String directory,ObjectMapper mapper,EmbeddingClient embeddings,PgVectorRepository repository,VectorSettings settings) {
        this.directory=Path.of(directory).toAbsolutePath().normalize();this.mapper=mapper;this.embeddings=embeddings;this.repository=repository;this.settings=settings;
    }
    /** 分页读取已导入 FAQ；关键词同时匹配来源、问题和答案。 */
    public Page list(int page,int size,String keyword) throws Exception {
        String needle=keyword==null?"":keyword.strip().toLowerCase(Locale.ROOT);
        List<Item> all=new ArrayList<>();
        if(Files.isDirectory(directory)) try(var paths=Files.list(directory)) {
            for(Path file:paths.filter(path -> path.getFileName().toString().endsWith(".json")).sorted().toList()) {
                var report=mapper.readValue(file.toFile(),DocumentImporter.Report.class);
                for(var faq:report.faqs()) {
                    var item=new Item(report.documentId(),report.parameters().chunkSize(),report.parameters().overlap(),faq.id(),report.source(),faq.question(),faq.answer());
                    String searchable=(item.source()+"\n"+item.question()+"\n"+item.answer()).toLowerCase(Locale.ROOT);
                    if(needle.isEmpty()||searchable.contains(needle)) all.add(item);
                }
            }
        }
        all.sort(Comparator.comparing(Item::source).thenComparing(Item::question));
        long total=all.size();int from=Math.min((page-1)*size,all.size()),to=Math.min(from+size,all.size());
        return new Page(List.copyOf(all.subList(from,to)),total,page,size);
    }
    /** 创建单条 FAQ，并立即写入当前向量库。 */
    public Item create(String source,String question,String answer,int chunkSize,int overlap) throws Exception {
        var existing=loadBySource(source);
        if(existing!=null&&(existing.parameters().chunkSize()!=chunkSize||existing.parameters().overlap()!=overlap))
            throw new IllegalArgumentException("同一来源已使用其他分块参数，请保持一致后再新增 FAQ");
        List<DocumentImporter.Faq> faqs=new ArrayList<>();
        if(existing!=null) faqs.addAll(existing.faqs());
        faqs.add(new DocumentImporter.Faq("new",question,answer));
        var report=new DocumentImporter(chunkSize,overlap).parse(source,markdown(faqs));
        persistAndIndex(report);
        if(existing!=null) Files.deleteIfExists(reportPath(existing.documentId(),chunkSize,overlap));
        var faq=report.faqs().stream().filter(item -> item.question().equals(question)&&item.answer().equals(answer)).reduce((first,second)->second).orElseThrow();
        return new Item(report.documentId(),chunkSize,overlap,faq.id(),report.source(),faq.question(),faq.answer());
    }
    /** 更新一条 FAQ；源文档编号会随内容变化，因此返回替换后的条目。 */
    public Item update(String documentId,int chunkSize,int overlap,String faqId,String question,String answer) throws Exception {
        var report=load(documentId,chunkSize,overlap);List<DocumentImporter.Faq> faqs=new ArrayList<>();boolean found=false;
        for(var faq:report.faqs()) {if(faq.id().equals(faqId)){faqs.add(new DocumentImporter.Faq(faq.id(),question,answer));found=true;}else faqs.add(faq);}
        if(!found) throw new IllegalArgumentException("FAQ 不存在或已被更新");
        var replacement=new DocumentImporter(chunkSize,overlap).parse(report.source(),markdown(faqs));
        persistAndIndex(replacement);Files.deleteIfExists(reportPath(documentId,chunkSize,overlap));
        var updated=replacement.faqs().stream().filter(faq -> faq.question().equals(question)&&faq.answer().equals(answer)).findFirst().orElseThrow();
        return new Item(replacement.documentId(),chunkSize,overlap,updated.id(),replacement.source(),updated.question(),updated.answer());
    }
    /** 删除一条 FAQ；删掉最后一条时同时移除对应来源的所有向量。 */
    public void delete(String documentId,int chunkSize,int overlap,String faqId) throws Exception {
        var report=load(documentId,chunkSize,overlap);var left=report.faqs().stream().filter(faq -> !faq.id().equals(faqId)).toList();
        if(left.size()==report.faqs().size()) throw new IllegalArgumentException("FAQ 不存在或已被删除");
        if(left.isEmpty()) repository.deleteBySource(report.source());
        else persistAndIndex(new DocumentImporter(chunkSize,overlap).parse(report.source(),markdown(left)));
        Files.deleteIfExists(reportPath(documentId,chunkSize,overlap));
    }
    private DocumentImporter.Report load(String id,int size,int overlap) throws Exception {
        Path path=reportPath(id,size,overlap);if(!Files.isRegularFile(path)) throw new NoSuchElementException("FAQ 来源不存在或已被更新");
        return mapper.readValue(path.toFile(),DocumentImporter.Report.class);
    }
    /** 同一来源只能维护一份当前报告，避免列表记录与向量库内容不一致。 */
    private DocumentImporter.Report loadBySource(String source) throws Exception {
        if(!Files.isDirectory(directory)) return null;
        DocumentImporter.Report found=null;
        try(var paths=Files.list(directory)) {
            for(Path file:paths.filter(path -> path.getFileName().toString().endsWith(".json")).toList()) {
                var report=mapper.readValue(file.toFile(),DocumentImporter.Report.class);
                if(!report.source().equals(source)) continue;
                if(found!=null) throw new IllegalArgumentException("同一来源存在多份报告，请先清理旧数据后再编辑");
                found=report;
            }
        }
        return found;
    }
    private Path reportPath(String id,int size,int overlap) {
        Path path=directory.resolve(id+"-"+size+"-"+overlap+".json").normalize();
        if(!path.startsWith(directory)) throw new IllegalArgumentException("报告路径无效");return path;
    }
    private void persistAndIndex(DocumentImporter.Report report) throws Exception {
        repository.checkReady();List<float[]> vectors=new ArrayList<>();var chunks=report.chunks();
        for(int offset=0;offset<chunks.size();offset+=16) vectors.addAll(embeddings.embed(chunks.subList(offset,Math.min(offset+16,chunks.size())).stream().map(settings::indexText).toList()));
        repository.replace(report,vectors);Files.createDirectories(directory);
        Path temporary=Files.createTempFile(directory,"faq-",".tmp");
        try {mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(),report);Files.move(temporary,reportPath(report.documentId(),report.parameters().chunkSize(),report.parameters().overlap()),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
        finally {Files.deleteIfExists(temporary);}
    }
    private static String markdown(List<DocumentImporter.Faq> faqs) {
        StringBuilder text=new StringBuilder();for(var faq:faqs) text.append("Q: ").append(faq.question()).append("\nA: ").append(faq.answer()).append("\n\n");return text.toString();
    }
}
