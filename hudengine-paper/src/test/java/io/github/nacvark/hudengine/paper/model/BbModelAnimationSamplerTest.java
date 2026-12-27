package io.github.nacvark.hudengine.paper.model;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BbModelAnimationSamplerTest {
    @Test void samplesIndependentBonePositionRotationAndScale() {
        var json=JsonParser.parseString("""
          {"elements":[],"outliner":[],"animations":[{"name":"attack","length":1,"loop":"once","animators":{
            "arm":{"keyframes":[
              {"channel":"position","time":0,"interpolation":"linear","data_points":[{"x":0,"y":0,"z":0}]},
              {"channel":"position","time":1,"interpolation":"linear","data_points":[{"x":10,"y":4,"z":2}]},
              {"channel":"rotation","time":0,"interpolation":"linear","data_points":[{"x":0,"y":0,"z":0}]},
              {"channel":"rotation","time":1,"interpolation":"linear","data_points":[{"x":0,"y":90,"z":0}]},
              {"channel":"scale","time":0,"interpolation":"linear","data_points":[{"x":1,"y":1,"z":1}]},
              {"channel":"scale","time":1,"interpolation":"linear","data_points":[{"x":2,"y":3,"z":4}]}
            ]},
            "eye":{"keyframes":[
              {"channel":"rotation","time":0,"interpolation":"linear","data_points":[{"x":0,"y":0,"z":0}]},
              {"channel":"rotation","time":1,"interpolation":"linear","data_points":[{"x":20,"y":0,"z":0}]}
            ]}
          }}]}""").getAsJsonObject();
        var animation=BbModelParser.parse(json).animations().get("attack");
        var pose=BbModelAnimationSampler.sample(animation,.5);
        assertEquals(5,pose.get("arm").position().x(),1e-9);
        assertEquals(2,pose.get("arm").position().y(),1e-9);
        assertEquals(45,pose.get("arm").rotation().y(),1e-9);
        assertEquals(1.5,pose.get("arm").scale().x(),1e-9);
        assertEquals(2,pose.get("arm").scale().y(),1e-9);
        assertEquals(2.5,pose.get("arm").scale().z(),1e-9);
        assertEquals(10,pose.get("eye").rotation().x(),1e-9);
    }

    @Test void wrapsLoopingClipsAndClampsOneShots() {
        var json=JsonParser.parseString("""
          {"elements":[],"outliner":[],"animations":[
            {"name":"loop","length":1,"loop":"loop","animators":{"bone":{"keyframes":[
              {"channel":"rotation","time":0,"interpolation":"linear","data_points":[{"x":0,"y":0,"z":0}]},
              {"channel":"rotation","time":1,"interpolation":"linear","data_points":[{"x":90,"y":0,"z":0}]}
            ]}}},
            {"name":"once","length":1,"loop":"once","animators":{"bone":{"keyframes":[
              {"channel":"rotation","time":0,"interpolation":"linear","data_points":[{"x":0,"y":0,"z":0}]},
              {"channel":"rotation","time":1,"interpolation":"linear","data_points":[{"x":90,"y":0,"z":0}]}
            ]}}}
          ]}""").getAsJsonObject();
        var animations=BbModelParser.parse(json).animations();
        assertEquals(45,BbModelAnimationSampler.sample(animations.get("loop"),1.5).get("bone").rotation().x(),1e-9);
        assertEquals(90,BbModelAnimationSampler.sample(animations.get("once"),4).get("bone").rotation().x(),1e-9);
    }

    @Test void stepInterpolationHoldsPreviousKeyframe() {
        var json=JsonParser.parseString("""
          {"elements":[],"outliner":[],"animations":[{"name":"step","length":1,"loop":"once","animators":{"bone":{"keyframes":[
            {"channel":"rotation","time":0,"interpolation":"step","data_points":[{"x":5,"y":0,"z":0}]},
            {"channel":"rotation","time":1,"interpolation":"linear","data_points":[{"x":30,"y":0,"z":0}]}
          ]}}}]}""").getAsJsonObject();
        var animation=BbModelParser.parse(json).animations().get("step");
        assertEquals(5,BbModelAnimationSampler.sample(animation,.7).get("bone").rotation().x(),1e-9);
    }
}
