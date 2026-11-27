package app.quietpdf;

import android.graphics.pdf.LoadParams;
import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.content.PdfPageTextContent;
import android.graphics.pdf.models.PageMatchBounds;
import android.os.ParcelFileDescriptor;
import java.io.IOException;
import java.util.List;

final class Modern {
    static PdfRenderer open(ParcelFileDescriptor fd,String password)throws IOException{
        return password==null?new PdfRenderer(fd):new PdfRenderer(fd,new LoadParams.Builder().setPassword(password).build());
    }
    static void search(PdfRenderer.Page page,int index,String term,List<ReaderActivity.Hit> out){
        for(PageMatchBounds m:page.searchText(term)){
            if(out.size()>=2000)break;
            out.add(new ReaderActivity.Hit(index,m.getBounds()));
        }
    }
    static String text(PdfRenderer.Page page){
        StringBuilder out=new StringBuilder();
        for(PdfPageTextContent item:page.getTextContents()){
            String s=item.getText();if(s==null||s.isEmpty())continue;
            if(out.length()>0)out.append('\n');
            out.append(s,0,Math.min(s.length(),250000-out.length()));
            if(out.length()>=250000)break;
        }
        return out.toString();
    }
}
