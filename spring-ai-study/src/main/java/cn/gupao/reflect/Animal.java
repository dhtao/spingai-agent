package cn.gupao.reflect;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;

public class Animal implements InvocationHandler {
    IEat eat;

    public Animal(IEat eat) {
        this.eat = eat;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        System.out.println("方法名称:" + method.getName());
        method.invoke(eat, args);
        return null;
    }
}
