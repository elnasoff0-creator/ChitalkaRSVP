package ru.reader.rsvp;
import java.math.BigDecimal;
final class NumericSettingMath {
    private NumericSettingMath(){}
    static String format(int n,int divisor){return BigDecimal.valueOf(n).divide(BigDecimal.valueOf(divisor)).stripTrailingZeros().toPlainString();}
    static Integer parse(String text,int min,int max,int step,int divisor){
        if(text==null||text.length()>32||step<=0||divisor<=0)return null;
        try{String value=text.trim().replace(',','.');if(!value.matches("[+-]?([0-9]+(\\.[0-9]*)?|\\.[0-9]+)"))return null;
            int n=new BigDecimal(value).multiply(BigDecimal.valueOf(divisor)).intValueExact();return n>=min&&n<=max&&(n-min)%step==0?n:null;
        }catch(Exception e){return null;}
    }
}
