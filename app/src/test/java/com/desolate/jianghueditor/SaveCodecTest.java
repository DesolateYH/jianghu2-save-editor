package com.desolate.jianghueditor;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class SaveCodecTest {
    private String sample() {
        return "\uFEFF{\n\"playername\":\"???\",\"saveTime\":\"test\","
            + "\"other\":{\"m_valueBase\":\"not player\"},"
            + "\"playerentity\":{\"1\":{\"m_valueBase\":\"{\\\"7\\\":3,\\\"6\\\":20,\\\"72\\\":1000}\","
            + "\"eyeliner\":1,\"Eyeliner\":2}},\"tail\":\"untouched\"}";
    }
    @Test public void modifiesOnlyPlayerNestedAttribute() throws Exception {
        String before=sample();
        String after=SaveCodec.patch(before,new JSONObject().put("7",20));
        assertEquals(20,SaveCodec.attributes(after).getInt("7"));
        assertEquals(20,SaveCodec.attributes(after).getInt("6"));
        assertEquals(1000,SaveCodec.attributes(after).getInt("72"));
        SaveCodec.Span a=SaveCodec.attributeSpan(before), b=SaveCodec.attributeSpan(after);
        assertEquals(before.substring(0,a.start()),after.substring(0,b.start()));
        assertEquals(before.substring(a.end()),after.substring(b.end()));
        assertTrue(after.startsWith("\uFEFF"));
        assertEquals("???",SaveCodec.meta(after,"playername"));
    }
    @Test public void multipleAndDecimalChanges() throws Exception {
        String result=SaveCodec.patch(sample(),new JSONObject().put("7",12.5).put("6",30));
        assertEquals(12.5,SaveCodec.attributes(result).getDouble("7"),0);
        assertEquals(30,SaveCodec.attributes(result).getInt("6"));
    }
    @Test public void refusesLockedAbsentAndInvalidValues() throws Exception {
        for(JSONObject change:new JSONObject[]{
            new JSONObject().put("72",10),new JSONObject().put("8",10),
            new JSONObject().put("7",-1),new JSONObject().put("7","20"),
            new JSONObject().put("7",1000000001L),new JSONObject().put("07",20)}) {
            try {SaveCodec.patch(sample(),change);fail("Should reject "+change);}
            catch(IllegalArgumentException expected){}
        }
    }
    @Test public void duplicateTargetRejected() throws Exception {
        try {
            SaveCodec.property("{\"7\":3,\"7\":4}",0,"7");
            fail("Duplicate field should be rejected");
        }catch(IllegalArgumentException expected){}
    }
    @Test public void realSaveSmokeTest() throws Exception {
        String file=System.getenv("JIANGHU_TEST_SAVE");
        if(file==null)return;
        byte[] bytes=java.nio.file.Files.readAllBytes(java.nio.file.Path.of(file));
        String original=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
        JSONObject old=SaveCodec.attributes(original);
        String updated=SaveCodec.patch(original,new JSONObject().put("7",20));
        assertEquals(20,SaveCodec.attributes(updated).getInt("7"));
        assertEquals(old.length(),SaveCodec.attributes(updated).length());
        SaveCodec.Span a=SaveCodec.attributeSpan(original),b=SaveCodec.attributeSpan(updated);
        assertEquals(original.substring(0,a.start()),updated.substring(0,b.start()));
        assertEquals(original.substring(a.end()),updated.substring(b.end()));
    }
}
