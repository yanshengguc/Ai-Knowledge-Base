package com.yansheng.aiknowledgebase;

import com.yansheng.aiknowledgebase.entity.FileEntity;
import com.yansheng.aiknowledgebase.mapper.FileMapper;
import com.yansheng.aiknowledgebase.mapper.LearningRecordMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.pooled.PooledDataSource;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

/** Real reviewed schema/Mapper contracts, only in the fixed runner's least-privilege disposable database. */
@Tag("integration")
class SchemaBootstrapMySqlIntegrationTest {
    private static final String CREATE_HEADER="CREATE DATABASE IF NOT EXISTS ai_knowledge_base DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci";
    private static final String USE_HEADER="USE ai_knowledge_base";
    private static final String STAGE_COMMENT="INDEX/INDEX_REPLACEMENT/CLEANUP/UNKNOWN; NULL is unclassified";
    private static final List<String> DROP_ORDER=List.of("learning_record","knowledge_outline_chunk","knowledge_outline_node","token_usage","knowledge_chunk","knowledge_file","knowledge","user");
    private static PooledDataSource source;
    private static SqlSessionFactory sessions;
    private static String database;
    private static String schema;

    @BeforeAll static void isolatedDatabase() throws Exception {
        assumeTrue(Boolean.getBoolean("aikb.schema.bootstrap.mysql.integration"),"Explicit disposable bootstrap opt-in required");
        String url=System.getenv("AIKB_LEARNING_MYSQL_URL"),user=System.getenv("AIKB_LEARNING_MYSQL_USER"),password=System.getenv("AIKB_LEARNING_MYSQL_PASSWORD");
        assertNotNull(url);assertNotNull(user);assertNotNull(password);assertTrue(user.matches("aikb_it_[0-9a-f]{12}"));
        assertTrue(url.startsWith("jdbc:mysql://"));URI uri=URI.create(url.substring(5));
        assertTrue(List.of("127.0.0.1","localhost").contains(uri.getHost()));assertTrue(uri.getPort()>0&&uri.getPort()<=65535&&uri.getPort()!=3306);
        assertNull(uri.getUserInfo());assertNull(uri.getFragment());assertTrue(uri.getPath().matches("/aikb_learning_it_[0-9a-f]{12}"));
        if(uri.getRawQuery()!=null)for(String option:uri.getRawQuery().split("&"))assertTrue(List.of("useSSL=false","allowPublicKeyRetrieval=true","serverTimezone=UTC","characterEncoding=UTF-8").contains(option));
        database=uri.getPath().substring(1);source=new PooledDataSource("com.mysql.cj.jdbc.Driver",url,user,password);
        schema=Files.readString(Path.of("docs/schema.sql"),StandardCharsets.UTF_8);
        try(Connection connection=source.getConnection()) {
            assertDatabase(connection);
            assertEquals("utf8mb4_unicode_ci",text(connection,"SELECT DEFAULT_COLLATION_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=DATABASE()"));
            // The runner account cannot manage any fixed application database: only the generated target is granted.
            assertEquals(0,number(connection,"SELECT COUNT(*) FROM information_schema.USER_PRIVILEGES WHERE PRIVILEGE_TYPE='CREATE' AND GRANTEE=CONCAT(CHAR(39),SUBSTRING_INDEX(CURRENT_USER(),'@',1),CHAR(39),'@',CHAR(39),SUBSTRING_INDEX(CURRENT_USER(),'@',-1),CHAR(39))"));
        }
        Configuration config=new Configuration();config.setMapUnderscoreToCamelCase(true);
        for(String name:List.of("File","LearningRecord")) {
            String path="mapper/"+name+"Mapper.xml";
            try(var xml=Resources.getResourceAsStream(path)){new XMLMapperBuilder(xml,config,path,config.getSqlFragments()).parse();}
        }
        config.setEnvironment(new Environment("isolated-schema-bootstrap",new JdbcTransactionFactory(),source));
        sessions=new SqlSessionFactoryBuilder().build(config);
    }
    @BeforeEach void emptyTarget() throws Exception {
        try(Connection connection=source.getConnection();Statement statement=connection.createStatement()) {
            assertDatabase(connection);
            for(String table:DROP_ORDER)statement.execute("DROP TABLE IF EXISTS `"+table+"`");
            assertEquals(0,number(connection,"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()"));
        }
    }
    @AfterAll static void close(){if(source!=null)source.forceCloseAll();}

    /** Use ScriptUtils' public execution/parser API against a recording JDBC boundary, not a homemade lexer. */
    private static List<String> statements(String script) throws Exception {
        List<String> result=new ArrayList<>();Connection recorder=mock(Connection.class);Statement statement=mock(Statement.class);
        when(recorder.createStatement()).thenReturn(statement);
        when(statement.execute(anyString())).thenAnswer(call->{result.add(call.getArgument(0));return false;});
        ScriptUtils.executeSqlScript(recorder,new EncodedResource(new ByteArrayResource(script.getBytes(StandardCharsets.UTF_8)),StandardCharsets.UTF_8));
        return result;
    }
    private static List<String> bindHeader(String script,String target) throws Exception {
        if(!target.matches("aikb_learning_it_[0-9a-f]{12}"))throw new IllegalArgumentException("Unexpected isolated target");
        List<String> result=new ArrayList<>(statements(script));
        if(result.size()<2||!CREATE_HEADER.equals(result.get(0))||!USE_HEADER.equals(result.get(1)))
            throw new IllegalArgumentException("Unexpected bootstrap database header");
        Pattern databaseCommand=Pattern.compile("(?is)^(?:USE\\b|(?:CREATE|ALTER|DROP)\\s+(?:DATABASE|SCHEMA)\\b).*");
        for(String statement:result.subList(2,result.size()))
            if(databaseCommand.matcher(statement).matches())throw new IllegalArgumentException("Unexpected extra database command");
        result.set(0,"CREATE DATABASE IF NOT EXISTS `"+target+"` DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_unicode_ci");
        result.set(1,"USE `"+target+"`");
        return result;
    }
    private static void execute(Connection connection,List<String> statements) throws Exception {
        assertDatabase(connection);
        try(Statement statement=connection.createStatement()) {
            for(int i=0;i<statements.size();i++) {
                try { statement.execute(statements.get(i)); }
                catch(SQLException e) { throw new SQLException("Bootstrap statement "+(i+1)+" failed [mysqlError="+e.getErrorCode()+", SQLState="+e.getSQLState()+"]: "+e.getMessage(),e.getSQLState(),e.getErrorCode(),e); }
            }
        }
        finally{assertDatabase(connection);}
    }
    private static void assertDatabase(Connection connection) throws SQLException {assertEquals(database,text(connection,"SELECT DATABASE()"));}
    private static String text(Connection connection,String query)throws SQLException {
        try(Statement statement=connection.createStatement();ResultSet result=statement.executeQuery(query)){assertTrue(result.next());return result.getString(1);}
    }
    private static long number(Connection connection,String query)throws SQLException {return Long.parseLong(text(connection,query));}
    private static FileEntity saveFile(FileMapper mapper) {
        FileEntity file=new FileEntity();file.setUserId(101L);file.setKnowledgeId(201L);file.setFileName("bootstrap.md");file.setFileType("text/markdown");file.setFileSize(12L);file.setStatus("PROCESSING");file.setCreateTime(LocalDateTime.now());file.setUpdateTime(LocalDateTime.now());mapper.saveFile(file);assertNotNull(file.getId());return file;
    }
    private static void parents(Connection connection)throws SQLException {
        try(Statement statement=connection.createStatement()) {
            statement.execute("INSERT INTO `user`(id,username,password) VALUES(101,'bootstrap-user','local-fixture')");
            statement.execute("INSERT INTO knowledge(id,user_id,author,title) VALUES(201,101,'bootstrap-user','fixture')");
        }
    }

    @Test void headerBindingPreservesBodyAndQuotedSemicolonsAndRejectsExtraDatabaseCommands() throws Exception {
        List<String> original=statements(schema),bound=bindHeader(schema,database);
        assertEquals(original.subList(2,original.size()),bound.subList(2,bound.size()),"Only the two approved database statements may change");
        String fileTable=bound.stream().filter(s->s.startsWith("CREATE TABLE IF NOT EXISTS knowledge_file ")).findFirst().orElseThrow();
        assertTrue(fileTable.contains("COMMENT '"+STAGE_COMMENT+"'"),"COMMENT semicolon must stay inside its SQL literal");
        assertThrows(IllegalArgumentException.class,()->bindHeader(schema.replace("USE ai_knowledge_base;","USE other_database;"),database));
        assertThrows(IllegalArgumentException.class,()->bindHeader(schema+"\nUSE other_database;",database));
        assertThrows(IllegalArgumentException.class,()->bindHeader(schema+" USE other_database;",database));
        assertThrows(IllegalArgumentException.class,()->bindHeader(schema+"\nCREATE DATABASE other_database;",database));
        assertThrows(IllegalArgumentException.class,()->bindHeader(schema+"\nUSE ai_knowledge_base;",database));
        assertThrows(IllegalArgumentException.class,()->bindHeader(schema,"ai_knowledge_base"));
    }

    @Test void completeOriginalBootstrapMustFinishAndProvideItsBaseStorageContracts() throws Exception {
        List<String> all=bindHeader(schema,database);
        try(Connection connection=source.getConnection()) {
            assertDoesNotThrow(()->execute(connection,all),"All original DDL must execute in order without ignoring SQL failures");
            Set<String> tables=new HashSet<>();
            try(Statement statement=connection.createStatement();ResultSet result=statement.executeQuery("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()")){while(result.next())tables.add(result.getString(1));}
            assertEquals(Set.of("user","knowledge","knowledge_file","knowledge_chunk","token_usage","knowledge_outline_node","knowledge_outline_chunk","learning_record"),tables);
            assertEquals(8,number(connection,"SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND ENGINE='InnoDB'"));
            assertEquals(7,number(connection,"SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE() AND DELETE_RULE='CASCADE'"));
            assertEquals(2,number(connection,"SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='knowledge_outline_chunk' AND INDEX_NAME='uk_outline_node_chunk' AND NON_UNIQUE=0"));
            assertEquals(1,number(connection,"SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='knowledge_chunk' AND INDEX_NAME='ft_content' AND INDEX_TYPE='FULLTEXT' AND COLUMN_NAME='content'"));
            parents(connection);assertEquals("user",text(connection,"SELECT role FROM `user` WHERE id=101"));
            SQLException duplicate=assertThrows(SQLException.class,()->{try(Statement statement=connection.createStatement()){statement.execute("INSERT INTO `user`(username,password) VALUES('bootstrap-user','duplicate')");}});assertEquals(1062,duplicate.getErrorCode());
        }
        try(SqlSession session=sessions.openSession(true)) {
            FileMapper files=session.getMapper(FileMapper.class);FileEntity file=saveFile(files);Connection connection=session.getConnection();
            try(Statement statement=connection.createStatement()) {
                statement.execute("INSERT INTO knowledge_chunk(id,file_id,chunk_index,content,content_length) VALUES(401,"+file.getId()+",0,'用户权限校验保护知识资料',14),(402,"+file.getId()+",1,'云朵天气温度预测',10)");
                assertEquals(401,number(connection,"SELECT id FROM knowledge_chunk WHERE MATCH(content) AGAINST('权限校验' IN NATURAL LANGUAGE MODE)"));
                assertEquals(1,number(connection,"SELECT COUNT(*) FROM knowledge_chunk WHERE MATCH(content) AGAINST('权限校验' IN NATURAL LANGUAGE MODE)"));
                statement.execute("INSERT INTO knowledge_outline_node(id,file_id,node_index,level,title,heading_path,source_start_offset,source_end_offset) VALUES(501,"+file.getId()+",0,1,'fixture','fixture',0,7)");
                statement.execute("INSERT INTO knowledge_outline_chunk(node_id,chunk_id,chunk_index) VALUES(501,401,0)");
                assertTrue(session.getMapper(LearningRecordMapper.class).schemaAvailable());
                statement.execute("INSERT INTO learning_record(user_id,file_id,original_node_id,chapter_title,question,reference_answer,sources_snapshot,source_hash,prompt_version,generation_model,generated_at) VALUES(101,"+file.getId()+",501,'fixture','question','answer','[]',REPEAT('a',64),'fixture','no-model-call',NOW())");
            }
            assertEquals(1,number(connection,"SELECT COUNT(*) FROM learning_record"));assertEquals(1,files.deleteById(file.getId()));
            for(String child:List.of("knowledge_chunk","knowledge_outline_node","knowledge_outline_chunk","learning_record"))assertEquals(0,number(connection,"SELECT COUNT(*) FROM "+child));
        }
    }

    @Test void originalFileTablePrefixMustSupportRealMapperErrorsAndFailureStages() throws Exception {
        List<String> all=bindHeader(schema,database);int fileTable=-1;
        for(int i=2;i<all.size();i++)if(all.get(i).startsWith("CREATE TABLE IF NOT EXISTS knowledge_file ")){fileTable=i;break;}
        assertTrue(fileTable>2);
        try(Connection connection=source.getConnection()) {
            // Deliberately focus on the untouched source's dependency prefix; full ordered DDL has its own test above.
            execute(connection,all.subList(0,fileTable+1));parents(connection);
            assertEquals(STAGE_COMMENT,text(connection,"SELECT COLUMN_COMMENT FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='knowledge_file' AND COLUMN_NAME='failure_stage'"));
        }
        assertDoesNotThrow(()->{
            try(SqlSession session=sessions.openSession(true)) {
                FileMapper mapper=session.getMapper(FileMapper.class);FileEntity file=saveFile(mapper);Long id=file.getId();
                assertEquals("PROCESSING",mapper.selectById(id).getStatus());assertEquals(1,mapper.selectFileByKnowledgeId(201L).size());assertEquals(1,mapper.selectPageByKnowledgeId(201L,10,0L).size());
                String reason="错".repeat(499)+"😀";assertEquals(500,reason.codePointCount(0,reason.length()));
                assertEquals(1,mapper.updateStatusWithStage(id,"FAILED",reason,"INDEX"));
                assertEquals(reason,mapper.selectById(id).getErrorMsg());assertEquals(reason,mapper.selectFileByKnowledgeId(201L).get(0).getErrorMsg());assertEquals("INDEX",mapper.selectFailureStages(List.of(id)).get(0).getFailureStage());
                assertEquals(1,mapper.updateStatusWithStage(id,"SUCCESS",null,null));
                assertEquals("SUCCESS",mapper.selectById(id).getStatus());assertNull(mapper.selectById(id).getErrorMsg());assertNull(mapper.selectFailureStages(List.of(id)).get(0).getFailureStage());
            }
        },"The real FileMapper must work against the original bootstrap table definition");
    }
}
