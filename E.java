import java.awt.*;import java.awt.event.*;import java.io.*;import java.util.zip.CRC32;import javax.swing.*;
public class E extends JPanel implements KeyListener{
static byte[] d;static int B=4,M=40,cols,rows,cap,n,i;
static void g(int w,int h){cols=(w-2*M-4*B)/B;rows=(h-2*M-4*B)/B;cap=cols*rows/8-11;if(cap>65535)cap=65535;n=(d.length+cap-1)/cap;}
static byte[] f(int k){byte[] f=new byte[cols*rows/8];int p=k*cap,l=d.length-p;if(l>cap)l=cap;
 f[0]=(byte)165;f[1]=(byte)(k>>8);f[2]=(byte)k;f[3]=(byte)(n>>8);f[4]=(byte)n;f[5]=(byte)(l>>8);f[6]=(byte)l;
 System.arraycopy(d,p,f,7,l);CRC32 c=new CRC32();c.update(f,0,7+l);long v=c.getValue();
 f[7+l]=(byte)(v>>>24);f[8+l]=(byte)(v>>>16);f[9+l]=(byte)(v>>>8);f[10+l]=(byte)v;return f;}
static void r(Graphics g,int k,int w,int h){byte[] f=f(k);int ow=cols*B+4*B,oh=rows*B+4*B;
 g.setColor(Color.WHITE);g.fillRect(0,0,w,h);g.setColor(Color.BLACK);g.fillRect(M,M,ow,oh);
 g.setColor(Color.WHITE);g.fillRect(M+B,M+B,ow-2*B,oh-2*B);g.setColor(Color.BLACK);
 for(int y=0;y<rows;y++)for(int x=0;x<cols;x++){int t=y*cols+x;if(t>=f.length*8)break;
  if(((f[t>>3]>>(7-(t&7)))&1)!=0)g.fillRect(M+2*B+x*B,M+2*B+y*B,B,B);}
 g.setColor(new Color(200,200,200));g.drawString((k+1)+"/"+n,M,M+oh+14);}
public void paintComponent(Graphics g){r(g,i,getWidth(),getHeight());}
public void keyPressed(KeyEvent e){int k=e.getKeyCode();if(k==27)System.exit(0);
 if((k==32||k==39)&&i<n-1)i++;else if(k==37&&i>0)i--;repaint();}
public void keyReleased(KeyEvent e){}public void keyTyped(KeyEvent e){}
public static void main(String[] a)throws Exception{if(a.length<1){System.out.println("java E <fichier> [bloc]");return;}
 if(a.length>1)B=Integer.parseInt(a[1]);File s=new File(a[0]);d=new byte[(int)s.length()];
 DataInputStream in=new DataInputStream(new FileInputStream(s));in.readFully(d);in.close();
 Dimension z=Toolkit.getDefaultToolkit().getScreenSize();g(z.width,z.height);
 CRC32 c=new CRC32();c.update(d);
 System.out.println("grille "+cols+" "+rows+"   "+cap+" octets/image   "+n+" images");
 System.out.println("CRC32 source = "+Long.toHexString(c.getValue()));
 JFrame fr=new JFrame();fr.setUndecorated(true);E p=new E();fr.setContentPane(p);
 fr.addKeyListener(p);fr.setDefaultCloseOperation(3);
 GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().setFullScreenWindow(fr);
 fr.setVisible(true);fr.requestFocus();}}
