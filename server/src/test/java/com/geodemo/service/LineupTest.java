package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.*;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.geodemo.service.LineupCatalog.*;
import static com.geodemo.service.LineupRouter.*;
import static com.geodemo.service.LineupExperiment.*;
import static com.geodemo.service.StrategyEvaluator.*;

class LineupTest {
    // Short extract from the official MT750 page. These offline tests do not create study records.
    final String origin="https://www.rapoo.cn/zh-CN/product/k8frck2c5cf1ogwa5kkogxro";
    final String category="无线办公鼠标";
    final String fragment="""
            <main><h2>MT750</h2><p>多模式无线锂电鼠标（2025版）</p>
            <p>· M+无线跨屏传输技术</p><p>跨电脑操作控制 文件传输共享</p>
            <p>· 50-4000DPI灵敏度</p><p>驱动支持50为单位微调</p><p>¥199</p></main>
            """;
    Product item(String name,String category){
        var page=new WorkspaceEvidence.Page(origin,Jsoup.parse(fragment),StrategyService.hash(fragment),Instant.EPOCH);
        return extract("D6",name,"雷柏",category,page);
    }
    @Test void requireExactHeadingAndCategory(){
        assertNull(item("MT760",category));
        assertNull(item("MT750","无线键盘"));
        var p=item("MT750",category);
        assertEquals(5,p.facts().size());
        assertTrue(p.facts().stream().allMatch(f->origin.equals(f.url())));
        assertTrue(OptimizationTools.price(p.facts().getLast()));
        assertTrue(keys(p,category).stream().noneMatch(k->k.contains("¥199")));
    }
    @Test void longerCodesAreNotCreditedToTheBaseModel(){
        var products=List.of("MT760","MT760 mini","MT760NL","MT760PRO").stream()
                .map(n->new Product("",n,"","",List.of(),List.of(),0)).toList();
        String text="雷柏 MT-760 MINI 以及 MT760 Pro 和 MT760NL";
        assertFalse(StrategyPolicy.hasVehicle(maskVariants(text,"MT760",products),"MT760"));
        assertTrue(StrategyPolicy.hasVehicle(maskVariants(text+"，也有 MT760。","MT760",products),"MT760"));
    }
    @Test void requireValidNonPriceEvidencePerCandidate()throws Exception{
        var items=List.of(item("MT750",category));
        var json=new ObjectMapper();
        String c="""
                {"code":"D6","refs":["F3"],"reason":"50-4000DPI"}""";
        String good="{\"need\":\"灵敏度\",\"choice\":\"D6\",\"why\":\"可调节\",\"candidates\":["+c+"]}";
        assertEquals("D6",decode(items,List.of(),json.readTree(good)).choice());
        for(String bad:List.of(good.replace("F3","F5"),good.replace("F3","F9"),good.replace("D6","D7"),
                good.replaceFirst("D6","D7"),good.replace(c,c+","+c)))
            assertThrows(IllegalArgumentException.class,()->decode(items,List.of(),json.readTree(bad)));
        assertEquals("NONE",decode(items,List.of(),json.readTree(good.replace(c,"").replace("D6","NONE"))).choice());
    }
    @Test void evidenceMovesWithItsQualifierAndKeepsOneDocument(){
        var p=item("MT750",category);
        var product=new Product(p.code(),p.name(),p.type(),p.price(),p.facts(),keys(p,category),10);
        var plan=new StrategyBuilder.Plan("MT760PRO","doc","","","",5,"","",1,
                List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(),"",List.of());
        var shelf=new Shelf(RULES,"雷柏",category,"",List.of(product),List.of(),"",119L,"",PLANNER,"",5,CHECK,null,null,null);
        var order=List.of("F4","F1","F3","F5","F2");
        var result=productPlan(plan,shelf,product,new Scored("D6",0,order));
        assertThrows(IllegalArgumentException.class,()->productPlan(plan,shelf,product,new Scored("D7",0,order)));
        assertTrue(result.candidate().size()>1);
        assertEquals(1L,result.candidate().stream().map(LocalIndex.Passage::document).distinct().count());
        var text=result.candidate().getFirst().text();
        assertTrue(text.contains("· 50-4000DPI灵敏度\n驱动支持50为单位微调\n· M+无线跨屏传输技术"));
        assertTrue(text.contains("非实时成交价"));
        assertFalse(text.contains("MT760PRO"));
    }
    Arm arm(int position,int rank,boolean valid,boolean pass){
        var result=new StrategyPolicy.Reading(true,rank,true,!valid,true,true);
        var side=new Side(position,0,List.of(),null,result);
        var check=new Audit(pass,"",List.of());
        return new Arm("MT750",15,side,check,List.of(),verified(side,check,5),"","");
    }
    @Test void onlyCompareValidatedRanks(){
        var top=arm(1,1,true,true);
        var third=arm(2,3,true,true);
        var invalid=arm(1,1,false,true);
        var outside=arm(6,1,true,true);
        assertEquals("GAIN",compare(third,top));
        assertEquals("KEEP",compare(top,top));
        assertEquals("REVERT",compare(top,third));
        assertEquals("GAIN",compare(invalid,third));
        assertEquals("REVERT",compare(third,arm(1,1,true,false)));
        assertEquals("REVERT",compare(top,outside));
        assertEquals("ABSTAIN",compare(top,null));
    }
}
