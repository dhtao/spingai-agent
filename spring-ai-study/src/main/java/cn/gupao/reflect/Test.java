package cn.gupao.reflect;

import java.lang.reflect.Proxy;

public class Test {
    public static void main(String[] args) {
        IEat d = new Dog();
        IEat p = (IEat) Proxy.newProxyInstance(d.getClass().getClassLoader(), d.getClass().getInterfaces(), new Animal(d));
        p.eat();
    }
}
