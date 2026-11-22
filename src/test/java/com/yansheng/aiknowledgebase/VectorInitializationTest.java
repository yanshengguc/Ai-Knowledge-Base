package com.yansheng.aiknowledgebase;

import com.alibaba.cloud.ai.autoconfigure.dashscope.DashScopeEmbeddingProperties;
import com.aliyun.dashvector.*;
import com.aliyun.dashvector.common.ErrorCode;
import com.aliyun.dashvector.models.*;
import com.aliyun.dashvector.models.requests.*;
import com.aliyun.dashvector.models.responses.Response;
import com.aliyun.dashvector.proto.Status;
import com.yansheng.aiknowledgebase.service.EmbeddingService;
import com.yansheng.aiknowledgebase.service.impl.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Minimal properties/services only: real init and API methods, SDK construction intercepted before any transport. */
class VectorInitializationTest {
    private static final String KNOWLEDGE="knowledge_chunk_vector", MEMORY="long_term_memory";
    private static final String DIMENSIONS="spring.ai.dashscope.embedding.options.dimensions";

    @Configuration(proxyBeanMethods=false)
    @EnableConfigurationProperties(DashScopeEmbeddingProperties.class)
    static class MinimalConfiguration {}

    @Test void declaredDefaultBindsToActualEmbeddingOptions() throws Exception {
        try(Fixture f=new Fixture()) {
            f.dimension=1024;f.explicitDimension=null;f.start();
            assertEquals(1024,f.options().getOptions().getDimensions());
            f.store().insert(11L,7L,"knowledge",f.embeddings.embed("knowledge"));
            assertEquals(1,f.store().countExisting(List.of(11L)));
            assertEquals(1024,f.knowledgeDocs.get("11").getVector().getValue().size());
        }
    }
    @Test void environment768BindsOptionsAndCreatesOnlyMemoryWithSameDimensionAndFiniteSecondsBudget() throws Exception {
        try(Fixture f=new Fixture()) {
            f.explicitDimension=null;f.environmentDimension="768";f.describeMode="missing";f.start();
            assertEquals(768,f.options().getOptions().getDimensions());
            assertEquals(List.of(new Creation(MEMORY,768,30)),f.creations);
            assertFalse(f.described.contains(KNOWLEDGE),"Memory must not infer its dimension from knowledge");
            f.assertNormalOperations();
        }
    }
    @Test void missingMemoryUsesExplicit768EvenWhenOldKnowledgeLookupFails() throws Exception {
        try(Fixture f=new Fixture()) {
            f.describeMode="missing";f.start();
            assertEquals(768,f.options().getOptions().getDimensions());
            assertEquals(List.of(new Creation(MEMORY,768,30)),f.creations);
        }
    }
    @Test void matchingExistingCollectionsRemainUsableWithoutCreation() throws Exception {
        try(Fixture f=new Fixture()) {
            f.start();assertEquals(768,f.options().getOptions().getDimensions());assertTrue(f.creations.isEmpty());
            f.assertNormalOperations();assertEquals(List.of(MEMORY),f.described);
        }
    }
    @ParameterizedTest @ValueSource(strings={"failed","null","null-meta","mismatch","unready","null-status","exception"})
    void knowledgeNeverPublishesAnUnverifiedHandleAndNeverCreates(String mode) throws Exception {
        try(Fixture f=new Fixture()) {
            f.knowledgeMode=mode;f.start();
            assertThrows(IllegalStateException.class,()->f.store().countExisting(List.of(11L)));
            assertTrue(f.creations.isEmpty());
        }
    }
    @ParameterizedTest @ValueSource(strings={"null","timeout","permission","unknown","exception","null-meta","mismatch","unready"})
    void memoryDoesNotCreateOrEmbedUnlessDescribeIsExactMissingOrReady(String mode) throws Exception {
        try(Fixture f=new Fixture()) {
            f.describeMode=mode;f.start();assertTrue(f.creations.isEmpty(),"Unconfirmed existence must not authorize creation");
            f.assertMemoryStopped();
        }
    }
    @ParameterizedTest @ValueSource(strings={"null","failed","duplicate","exception"})
    void failedOrUnknownCreateResponseCannotEnableMemory(String mode) throws Exception {
        try(Fixture f=new Fixture()) {
            f.describeMode="missing";f.createMode=mode;f.start();
            assertEquals(1,f.creations.size());f.assertMemoryStopped();
        }
    }
    @ParameterizedTest @ValueSource(strings={"failed","null","null-meta","mismatch","unready","null-status","exception"})
    void successfulVoidCreateStillRequiresVerifiedFinalMemoryHandle(String mode) throws Exception {
        try(Fixture f=new Fixture()) {
            f.describeMode="missing";f.memoryMode=mode;f.start();
            assertEquals(1,f.creations.size());f.assertMemoryStopped();
        }
    }
    @Test void failedReinitializationClearsPreviouslyUsableKnowledgeAndMemory() throws Exception {
        try(Fixture f=new Fixture()) {
            f.start();f.knowledgeMode="exception";f.describeMode="exception";
            assertDoesNotThrow(f.store()::init);assertDoesNotThrow(f.memory()::init);
            assertThrows(IllegalStateException.class,()->f.store().countExisting(List.of(11L)));
            f.assertMemoryStopped();assertTrue(f.creations.isEmpty());
        }
    }
    @ParameterizedTest @ValueSource(ints={0,-1})
    void nonPositiveDimensionStopsBeforeAnySdkConstruction(int dimension) throws Exception {
        try(Fixture f=new Fixture()) {
            f.explicitDimension=String.valueOf(dimension);f.start();
            assertEquals(0,f.clients.constructed().size());f.assertMemoryStopped();
            assertThrows(IllegalStateException.class,()->f.store().countExisting(List.of(11L)));
        }
    }

    record Creation(String name,int dimension,Integer timeoutSeconds) {}
    static class Fixture implements AutoCloseable {
        final EmbeddingService embeddings=mock(EmbeddingService.class);
        final Map<String,Doc> knowledgeDocs=new LinkedHashMap<>(),memoryDocs=new LinkedHashMap<>();
        final List<Creation> creations=new ArrayList<>();final List<String> described=new ArrayList<>();
        int dimension=768;Integer createdDimension;
        String explicitDimension="768",environmentDimension,describeMode="existing",createMode="success",knowledgeMode="ready",memoryMode="ready";
        AnnotationConfigApplicationContext context;MockedConstruction<DashVectorClient> clients;
        void start() throws Exception {
            DashVectorCollection knowledge=collection(KNOWLEDGE,knowledgeDocs),memory=collection(MEMORY,memoryDocs);
            clients=mockConstruction(DashVectorClient.class,(client,construction)->{
                when(client.get(anyString())).thenAnswer(call->{
                    String name=call.getArgument(0),mode=KNOWLEDGE.equals(name)?knowledgeMode:memoryMode;
                    if(mode.equals("exception"))throw new IllegalStateException("controlled get failure");
                    return mode.equals("null")?null:KNOWLEDGE.equals(name)?knowledge:memory;
                });
                when(client.describe(anyString())).thenAnswer(call->{
                    String name=call.getArgument(0);described.add(name);
                    // Real failed response keeps the old 1536 fallback/create path executable for defect RED.
                    if(!MEMORY.equals(name))return Response.create(ErrorCode.UNKNOWN.getCode(),"controlled source lookup failure","fixture",null);
                    return switch(describeMode){
                        case "missing"->Response.create(ErrorCode.INEXISTENT_COLLECTION.getCode(),"missing","fixture",null);
                        case "null"->null;
                        case "timeout"->Response.create(ErrorCode.TIMEOUT.getCode(),"collection does not exist (untrusted message)","fixture",null);
                        case "permission"->Response.create(-401,"permission denied","fixture",null);
                        case "unknown"->Response.create(ErrorCode.UNKNOWN.getCode(),"unknown","fixture",null);
                        case "exception"->throw new IllegalStateException("controlled describe failure");
                        case "null-meta"->Response.create(0,"OK","fixture",null);
                        case "mismatch"->Response.create(0,"OK","fixture",meta(MEMORY,1536,Status.SERVING.name()));
                        case "unready"->Response.create(0,"OK","fixture",meta(MEMORY,dimension,Status.INITIALIZED.name()));
                        default->Response.create(0,"OK","fixture",meta(MEMORY,dimension,Status.SERVING.name()));
                    };
                });
                when(client.create(anyString(),anyInt())).thenAnswer(call->{creations.add(new Creation(call.getArgument(0),call.getArgument(1),null));createdDimension=call.getArgument(1);return createResponse();});
                when(client.create(any(CreateCollectionRequest.class))).thenAnswer(call->{CreateCollectionRequest request=call.getArgument(0);creations.add(new Creation(request.getName(),request.getDimension(),request.getTimeout()));createdDimension=request.getDimension();return createResponse();});
            });
            context=new AnnotationConfigApplicationContext();
            // Deterministic fixture environment: never consume the current user's environment or credentials.
            var sources=context.getEnvironment().getPropertySources();sources.remove("systemEnvironment");sources.remove("systemProperties");
            Map<String,Object> properties=new HashMap<>();
            try(var lines=Files.lines(Path.of("src/main/resources/application.properties"))) {
                lines.filter(line->line.startsWith("spring.ai.dashscope.embedding.options.")).forEach(line->{int separator=line.indexOf('=');properties.put(line.substring(0,separator),line.substring(separator+1));});
            }
            properties.put("dashvector.api-key","offline-fixture");properties.put("dashvector.endpoint","offline-fixture");properties.put("memory.governance.enabled","false");
            if(explicitDimension!=null)properties.put(DIMENSIONS,explicitDimension);
            if(environmentDimension!=null)properties.put("EMBEDDING_DIMENSIONS",environmentDimension);
            sources.addFirst(new MapPropertySource("vector-init-fixture",properties));
            context.register(MinimalConfiguration.class);context.registerBean(EmbeddingService.class,()->embeddings);
            context.registerBean(VectorStoreServiceImpl.class);context.registerBean(LongTermMemoryServiceImpl.class);
            when(embeddings.embed(anyString())).thenAnswer(call->new float[options().getOptions().getDimensions()]);
            assertDoesNotThrow(context::refresh);
        }
        Response<Void> createResponse() {
            return switch(createMode){
                case "null"->null;
                case "failed"->Response.create(ErrorCode.UNKNOWN.getCode(),"create failed","fixture",null);
                case "duplicate"->Response.create(ErrorCode.DUPLICATE_COLLECTION.getCode(),"creation race","fixture",null);
                case "exception"->throw new IllegalStateException("controlled create failure");
                default->Response.create(0,"OK","fixture",null); // Void output is legitimately null.
            };
        }
        CollectionMeta meta(String name,int dimensions,String status) {
            CollectionMeta meta=mock(CollectionMeta.class);when(meta.getName()).thenReturn(name);when(meta.getDimension()).thenReturn(dimensions);when(meta.getStatus()).thenReturn(status);return meta;
        }
        DashVectorCollection collection(String name,Map<String,Doc> storage) {
            DashVectorCollection collection=mock(DashVectorCollection.class);
            when(collection.isSuccess()).thenAnswer(call->!mode(name).equals("failed"));
            when(collection.getCode()).thenAnswer(call->mode(name).equals("failed")?ErrorCode.TIMEOUT.getCode():0);
            when(collection.getCollectionMeta()).thenAnswer(call->{String mode=mode(name);if(mode.equals("null-meta"))return null;return meta(name,mode.equals("mismatch")?1536:MEMORY.equals(name)&&createdDimension!=null?createdDimension:dimension,mode.equals("null-status")?null:mode.equals("unready")?Status.INITIALIZED.name():Status.SERVING.name());});
            when(collection.upsert(any(UpsertDocRequest.class))).thenAnswer(call->write(call.getArgument(0),storage));
            when(collection.insert(any(InsertDocRequest.class))).thenAnswer(call->write(call.getArgument(0),storage));
            when(collection.fetch(any(FetchDocRequest.class))).thenAnswer(call->{FetchDocRequest request=call.getArgument(0);Map<String,Doc> found=new HashMap<>();for(String id:request.getIds())if(storage.containsKey(id))found.put(id,storage.get(id));return Response.create(0,"OK","fixture",found);});
            when(collection.query(any(QueryDocRequest.class))).thenAnswer(call->{QueryDocRequest request=call.getArgument(0);String user=request.getFilter().substring("user_id = ".length());List<Doc> found=storage.values().stream().filter(doc->String.valueOf(doc.getFields().get("user_id")).equals(user)).limit(request.getTopk()).toList();return Response.create(0,"OK","fixture",found);});
            return collection;
        }
        String mode(String name){return KNOWLEDGE.equals(name)?knowledgeMode:memoryMode;}
        Response<List<DocOpResult>> write(WriteDocRequest<?> request,Map<String,Doc> storage) {
            List<DocOpResult> results=new ArrayList<>();for(Doc doc:request.getDocs()){storage.put(doc.getId(),doc);results.add(DocOpResult.builder().id(doc.getId()).code(0).message("OK").build());}return Response.create(0,"OK","fixture",results);
        }
        DashScopeEmbeddingProperties options(){return context.getBean(DashScopeEmbeddingProperties.class);}
        VectorStoreServiceImpl store(){return context.getBean(VectorStoreServiceImpl.class);}
        LongTermMemoryServiceImpl memory(){return context.getBean(LongTermMemoryServiceImpl.class);}
        void assertNormalOperations() {
            store().insert(11L,7L,"knowledge",embeddings.embed("knowledge"));assertEquals(1,store().countExisting(List.of(11L)));assertEquals(768,knowledgeDocs.get("11").getVector().getValue().size());
            memory().remember(7L,"user-seven-memory");assertEquals(List.of("user-seven-memory"),memory().recall(7L,"query",3));assertTrue(memory().recall(8L,"query",3).isEmpty());
            assertEquals(1,memoryDocs.size());assertEquals(768,memoryDocs.values().iterator().next().getVector().getValue().size());
        }
        void assertMemoryStopped() {
            assertDoesNotThrow(()->memory().remember(7L,"disabled memory"));assertTrue(memory().recall(7L,"disabled query",3).isEmpty());assertTrue(memoryDocs.isEmpty());verifyNoInteractions(embeddings);
        }
        @Override public void close(){if(context!=null)context.close();if(clients!=null)clients.close();}
    }
}
