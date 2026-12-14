package com.mengxu.douban;

import com.mengxu.douban.model.Movie;
import java.util.List;
import java.util.Optional;

public final class DemoData {
    private DemoData() {
    }

    public static List<Movie> movies() {
        return List.of(
                movie(
                        "demo-001", "好东西", "9.1", "2024", "中国大陆", "123分钟",
                        "邵艺辉", "宋佳 / 钟楚曦 / 曾慕梅", "剧情 / 喜剧",
                        "两个女性在生活与关系中重新确认自我，幽默、轻盈，又保留真实的疼痛。"
                ),
                movie(
                        "demo-002", "破·地狱", "8.5", "2024", "中国香港", "126分钟",
                        "陈茂贤", "黄子华 / 许冠文 / 卫诗雅", "剧情 / 家庭",
                        "一场关于殡葬行业的家庭故事，在告别与和解之间重新理解生命。"
                ),
                movie(
                        "demo-003", "雄狮少年2", "8.4", "2024", "中国大陆", "133分钟",
                        "孙海鹏", "李昕 / 陈业雄 / 郭皓", "动画 / 喜剧 / 动作",
                        "少年阿娟来到上海，在现实压力与新的赛场上再次证明自己。"
                ),
                movie(
                        "demo-004", "小小的我", "7.5", "2024", "中国大陆", "131分钟",
                        "杨荔钠", "易烊千玺 / 林晓杰 / 蒋勤勤", "剧情 / 家庭",
                        "一位脑瘫青年努力走入社会，在亲情、尊严与成长中寻找自己的位置。"
                ),
                movie(
                        "demo-005", "误判", "7.2", "2024", "中国大陆 / 中国香港", "118分钟",
                        "甄子丹", "甄子丹 / 张智霖 / 许冠文", "剧情 / 动作 / 犯罪",
                        "律政与动作线索交织，一桩复杂案件把检察官推向更大的危险。"
                ),
                movie(
                        "demo-006", "孤星计划", "7.0", "2024", "中国大陆", "105分钟",
                        "徐展雄", "王源 / 张雪迎 / 梁靖康", "剧情 / 悬疑",
                        "动荡年代里，一群青年因共同理想走到一起，执行一场秘密行动。"
                ),
                movie(
                        "demo-007", "如父如子", "8.3", "2013", "日本", "120分钟",
                        "是枝裕和", "福山雅治 / 尾野真千子 / 真木阳子", "剧情 / 家庭",
                        "两个家庭因孩子被抱错的意外相遇，血缘与陪伴成为无法回避的选择。"
                ),
                movie(
                        "demo-008", "燃烧", "8.0", "2018", "韩国", "148分钟",
                        "李沧东", "刘亚仁 / 史蒂文·元 / 全钟瑞", "剧情 / 悬疑",
                        "青年之间的相遇逐渐滑向不可解释的谜团，欲望和阶层阴影悄然蔓延。"
                ),
                movie(
                        "demo-009", "沙丘2", "8.2", "2024", "美国 / 加拿大", "166分钟",
                        "丹尼斯·维伦纽瓦", "提莫西·查拉梅 / 赞达亚 / 丽贝卡·弗格森",
                        "科幻 / 冒险 / 剧情",
                        "保罗与契妮和弗雷曼人并肩前行，在复仇、预言与命运之间做出选择。"
                ),
                movie(
                        "demo-010", "机器人之梦", "9.0", "2023", "西班牙 / 法国", "102分钟",
                        "巴勃罗·贝格尔", "动画角色配音", "动画 / 剧情 / 音乐",
                        "一只孤独的小狗与机器人成为朋友，又在漫长分离中学会释怀与继续生活。"
                )
        );
    }

    public static Optional<Movie> findById(String id) {
        return movies().stream().filter(movie -> movie.id().equals(id)).findFirst();
    }

    private static Movie movie(
            String id,
            String title,
            String score,
            String year,
            String region,
            String duration,
            String director,
            String actors,
            String genres,
            String summary
    ) {
        return new Movie(
                id,
                title,
                null,
                score,
                String.valueOf(12000 + Math.abs(id.hashCode() % 80000)),
                year,
                region,
                duration,
                director,
                actors,
                genres,
                year + "-01-01",
                null,
                "https://movie.douban.com/",
                summary,
                "此条目为网络不可用时的界面演示数据，不代表实时排片。"
        );
    }
}
