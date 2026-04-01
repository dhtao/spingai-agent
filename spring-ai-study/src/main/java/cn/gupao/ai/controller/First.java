package cn.gupao.ai.controller;

public class First {
    private static String address = "xxx";
    private String name;
    private final int age;

    public First(String name, int age) {
        this.name = name;
        this.age = age;
    }

    public static void main(String[] args) {
        First first = new First("a", 12);
        First first1 = new First("b", 13);
        System.out.println("address::a " + first.address);
        System.out.println("name::a " + first.name);
        System.out.println("age::a " + first.age);
        System.out.println("address::b " + first1.address);
        System.out.println("name::b " + first1.name);
        System.out.println("age::b " + first1.age);
        first.address = "mmm";
        System.out.println("address::a " + first.address);
        new Thread(() -> {
            System.out.println("address::b " + first1.address);
        }).start();

    }
}
