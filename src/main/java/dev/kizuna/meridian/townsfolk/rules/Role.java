package dev.kizuna.meridian.townsfolk.rules;

/**
 * 镇上的人按做什么分的几类。每类有自己的名字键、说话的口气和挨打时的反应；长相从群演里按性别年纪挑（见 {@link Faces}）。
 */
public enum Role {
    /** 镇门牌坊下的守卫，日夜在岗，挨打还手，附近有人行凶会过去。 */
    GUARD("guard", true, true, "男", "壮"),
    /** 镖局的镖师，白天在练武场，挨打还手。 */
    ESCORT("escort", true, false, "男", "壮"),
    /** 镖局管事，守着院子和正厅。 */
    STEWARD("steward", false, false, "男", null),
    /** 看祠堂的老人。 */
    ELDER("elder", false, false, null, "老"),
    /** 住户：白天在自家、街上、井边、茶摊，夜里回床。 */
    RESIDENT("resident", false, false, null, null),
    /** 挑担的：在城门和各家铺子门口之间来回。 */
    PORTER("porter", false, false, "男", "壮"),
    /** 闲逛的：看榜、喝茶、逛街。 */
    IDLER("idler", false, false, null, null),
    /** 带兵器的江湖人：住在客栈，酒肆里坐、街上走，挨打还手。 */
    WANDERER("wanderer", true, false, "男", null),
    /** 驿站的马夫。 */
    GROOM("groom", false, false, "男", null),
    /** 客栈、茶亭的伙计。 */
    WAITER("waiter", false, false, "男", "少"),
    /** 同类铺子开了第二家时那一家站柜的：能搭话，不做买卖。各类铺子头一家的掌柜归商人附属。 */
    KEEPER("keeper", false, false, null, null);

    private final String key;
    private final boolean fights;
    private final boolean watch;
    private final String sex;
    private final String age;

    Role(String key, boolean fights, boolean watch, String sex, String age) {
        this.key = key;
        this.fights = fights;
        this.watch = watch;
        this.sex = sex;
        this.age = age;
    }

    /** 语言键、反应配置键、人物键里的那一段。 */
    public String key() {
        return key;
    }

    /** 挨打是还手还是逃。 */
    public boolean fights() {
        return fights;
    }

    /** 看场子：附近有人挨打会过去打那个动手的。 */
    public boolean watch() {
        return watch;
    }

    /** 长相限定的性别（男、女），不限为空。 */
    public String sex() {
        return sex;
    }

    /** 长相限定的年纪（少、壮、老），不限为空。 */
    public String age() {
        return age;
    }
}
