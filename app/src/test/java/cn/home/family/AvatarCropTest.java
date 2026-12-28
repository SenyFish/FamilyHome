package cn.home.family;

import org.junit.Test;
import static org.junit.Assert.*;

public class AvatarCropTest {
    @Test public void startsAndResetsAtImageCenter() {
        AvatarEditor.Crop crop=new AvatarEditor.Crop(900,400);
        assertEquals(400,crop.span,.001f);
        assertEquals(250,crop.x,.001f);
        assertEquals(0,crop.y,.001f);
        crop.zoom(2,.5f,.5f);
        crop.drag(1,2);
        crop.reset();
        assertEquals(250,crop.x,.001f);
        assertEquals(1,crop.factor(),.001f);
        assertEquals(0,crop.y,.001f);
        AvatarEditor.Crop tall=new AvatarEditor.Crop(101,600);
        assertEquals(249.5f,tall.y,.001f);
        assertEquals(0,tall.x,.001f);
    }
    @Test public void pinchKeepsAnchorAndPanningStaysWithinSource() {
        AvatarEditor.Crop crop=new AvatarEditor.Crop(600,900);
        float x=crop.x+crop.span*.25f,y=crop.y+crop.span*.75f;
        crop.zoom(2,.25f,.75f);
        assertEquals(x,crop.x+crop.span*.25f,.001f);
        assertEquals(y,crop.y+crop.span*.75f,.001f);
        crop.drag(100,-101);
        assertEquals(0,crop.x,.001f);
        assertEquals(600,crop.y,.001f);
        crop.zoom(8,1,1);
        assertEquals(3,crop.factor(),.001f);
        crop.drag(-200,100);
        assertEquals(400,crop.x,.001f);
        assertEquals(0,crop.y,.001f);
        crop.zoom(.5f,.5f,.5f);
        assertEquals(1,crop.factor(),.001f);
        assertEquals(0,crop.x,.001f);
    }
    @Test public void invalidPhotosCannotBeCropped() {
        assertThrows(IllegalArgumentException.class,()->new AvatarEditor.Crop(10,0));
        assertThrows(IllegalArgumentException.class,()->new AvatarEditor.Crop(-1,8));
    }
}
