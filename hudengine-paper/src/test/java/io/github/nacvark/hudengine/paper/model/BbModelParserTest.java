package io.github.nacvark.hudengine.paper.model;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BbModelParserTest{
 @Test void readsCubeBoneAndArrayBasedAnimationKeyframes(){
  var json=JsonParser.parseString("""
   {"name":"AK47","texture_width":64,"texture_height":64,
    "elements":[{"uuid":"cube-1","name":"Body","from":[0,0,0],"to":[4,2,1],"faces":{}}],
    "outliner":[{"uuid":"root","name":"root","origin":[0,0,0],"children":["cube-1",{"uuid":"bolt","name":"bolt","origin":[1,0,0],"children":[]}]}],
    "animations":[{"name":"reload","length":1.2,"loop":"once","animators":{"bolt":{"keyframes":[
     {"channel":"rotation","time":1,"interpolation":"catmullrom","data_points":[{"x":90,"y":0,"z":0}]},
     {"channel":"rotation","time":0,"interpolation":"linear","data_points":[{"x":0,"y":0,"z":0}]}
    ]}}}]}
   """).getAsJsonObject();
  BbModelData m=BbModelParser.parse(json);assertEquals("AK47",m.name());assertEquals(64,m.textureWidth());assertEquals(1,m.elements().size());
  assertEquals("root",m.bones().getFirst().name());assertEquals("bolt",m.bones().getFirst().children().getFirst().name());assertEquals("root",m.cubeBoneUuids().get("cube-1"));
  assertEquals(2,m.animations().get("reload").keyframes().size());assertEquals(0,m.animations().get("reload").keyframes().getFirst().time());
  assertFalse(m.animations().get("reload").loop());assertEquals("bolt",m.animations().get("reload").keyframes().getFirst().animatorUuid());
 }
 @Test void detectsNamedAttackAnimation(){
  var json=JsonParser.parseString("""
   {"elements":[],"outliner":[{"uuid":"weapon","name":"weapon","origin":[0,0,0],"children":[]}],"animations":[{"name":"attack","length":0.35,"loop":"once","animators":{"weapon":{"keyframes":[{"channel":"rotation","time":0,"interpolation":"linear","data_points":[{"x":0,"y":0,"z":0}]},{"channel":"rotation","time":0.35,"interpolation":"linear","data_points":[{"x":0,"y":90,"z":0}]}]}}}]}
   """).getAsJsonObject();
  BbModelData model=BbModelParser.parse(json);assertTrue(model.animations().containsKey("attack"));assertFalse(model.animations().get("attack").loop());assertEquals("weapon",model.animations().get("attack").keyframes().getFirst().animatorUuid());
 }
}