import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Test-only off-centre portrait for the Android Photo Picker. No personal data. */
class AvatarFixture {
    public static void main(String[] args) throws Exception {
        BufferedImage img=new BufferedImage(1080,720,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0,30,new Color(0xffefbd),980,700,new Color(0xffac6c)));
        g.fillRect(0,0,1080,720);
        g.setColor(new Color(0xfff9df));g.fillOval(60,90,170,170);
        g.translate(175,0);
        Color hair=new Color(0x352e43),skin=new Color(0xffcfac);
        g.setColor(hair);
        g.fillRoundRect(246,55,494,650,475,450);
        g.setColor(new Color(0x18796e));g.fillRoundRect(173,544,633,605,410,366);
        g.setColor(new Color(0xf4fff9));g.fillOval(385,542,219,146);
        g.setColor(new Color(0xe69b7b));g.fillRoundRect(423,460,143,170,135,128);
        g.setColor(skin);g.fillOval(257,296,120,121);g.fillOval(608,296,120,121);
        g.fillRoundRect(308,117,369,423,352,331);
        g.setColor(hair);
        g.rotate(-.55,382,179);g.fillOval(267,106,263,134);g.rotate(.55,382,179);
        g.rotate(.66,580,163);g.fillOval(459,101,253,138);g.rotate(-.66,580,163);
        g.fillOval(388,307,28,45);g.fillOval(568,307,28,45);
        g.setColor(new Color(0xff9586));g.fillOval(337,369,68,37);g.fillOval(576,369,68,37);
        g.setStroke(new BasicStroke(15,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0xb04e45));g.drawArc(449,370,91,74,207,129);
        g.setColor(new Color(0xfffce0));g.fillOval(278,399,31,31);g.fillOval(680,399,31,31);
        g.dispose();
        if(!ImageIO.write(img,"png",new File(args[0])))throw new IllegalStateException("Missing PNG writer");
    }
}
