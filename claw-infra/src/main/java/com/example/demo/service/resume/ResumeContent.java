package com.example.demo.service.resume;

import java.util.List;

/**
 * 一页简历结构化内容，绑定 {@code classic-single} 印刷风模板（蓝标题、日期右对齐）。
 *
 * @param basics        姓名、联系方式、状态行、个人总结
 * @param education     教育经历
 * @param internships   实习经历
 * @param experience    正式工作经历；实习请放 internships
 * @param projects      项目经历
 * @param skills        技能关键词
 * @param certificates  证书
 * @param languages     语言
 * @param hobbies       爱好
 * @param awards        荣誉奖项
 */
public record ResumeContent(
        Basics basics,
        List<Education> education,
        List<Experience> internships,
        List<Experience> experience,
        List<Project> projects,
        List<String> skills,
        List<String> certificates,
        List<String> languages,
        List<String> hobbies,
        List<String> awards) {

    /**
     * @param basics        基础信息
     * @param education     教育
     * @param internships   实习
     * @param experience    工作
     * @param projects      项目
     * @param skills        技能
     * @param certificates  证书
     * @param languages     语言
     * @param hobbies       爱好
     * @param awards        奖项
     */
    public ResumeContent {
        education = education == null ? List.of() : List.copyOf(education);
        internships = internships == null ? List.of() : List.copyOf(internships);
        experience = experience == null ? List.of() : List.copyOf(experience);
        projects = projects == null ? List.of() : List.copyOf(projects);
        skills = skills == null ? List.of() : List.copyOf(skills);
        certificates = certificates == null ? List.of() : List.copyOf(certificates);
        languages = languages == null ? List.of() : List.copyOf(languages);
        hobbies = hobbies == null ? List.of() : List.copyOf(hobbies);
        awards = awards == null ? List.of() : List.copyOf(awards);
    }

    /**
     * 简历页眉与个人总结。
     *
     * @param name       姓名（必填）
     * @param phone      电话
     * @param email      邮箱
     * @param city       城市
     * @param tagline    状态行，如「Java后端工程师 | 南京 | 期望薪资: 6k-8k」
     * @param summary    个人总结正文
     * @param wechat     微信号
     * @param targetRole 求职意向
     * @param salary     期望薪资（须保留数字，如 6k-8k）
     * @param personal   个人简况，如「男 | 19 | 汉 | 群众」
     */
    public record Basics(
            String name,
            String phone,
            String email,
            String city,
            String tagline,
            String summary,
            String wechat,
            String targetRole,
            String salary,
            String personal) {

        /**
         * @param name       姓名
         * @param phone      电话
         * @param email      邮箱
         * @param city       城市
         * @param tagline    状态行
         * @param summary    个人总结
         * @param wechat     微信号
         * @param targetRole 求职意向
         * @param salary     期望薪资
         * @param personal   个人简况
         */
        public Basics {
            name = name == null ? "" : name;
            phone = phone == null ? "" : phone;
            email = email == null ? "" : email;
            city = city == null ? "" : city;
            tagline = tagline == null ? "" : tagline;
            summary = summary == null ? "" : summary;
            wechat = wechat == null ? "" : wechat;
            targetRole = targetRole == null ? "" : targetRole;
            salary = salary == null ? "" : salary;
            personal = personal == null ? "" : personal;
        }
    }

    /**
     * 教育经历。
     *
     * @param school  学校
     * @param degree  学历
     * @param major   专业
     * @param college 学院
     * @param city    城市
     * @param time    时间段（右对齐）
     * @param bullets 课程/说明要点
     */
    public record Education(
            String school,
            String degree,
            String major,
            String college,
            String city,
            String time,
            List<String> bullets) {

        /**
         * @param school  学校
         * @param degree  学历
         * @param major   专业
         * @param college 学院
         * @param city    城市
         * @param time    时间
         * @param bullets 要点
         */
        public Education {
            school = school == null ? "" : school;
            degree = degree == null ? "" : degree;
            major = major == null ? "" : major;
            college = college == null ? "" : college;
            city = city == null ? "" : city;
            time = time == null ? "" : time;
            bullets = bullets == null ? List.of() : List.copyOf(bullets);
        }
    }

    /**
     * 实习或工作条目。
     *
     * @param company    公司
     * @param title      职位
     * @param location   地点
     * @param time       时间段
     * @param bullets    要点
     * @param department 部门
     */
    public record Experience(
            String company,
            String title,
            String location,
            String time,
            List<String> bullets,
            String department) {

        /**
         * @param company    公司
         * @param title      职位
         * @param location   地点
         * @param time       时间
         * @param bullets    要点
         * @param department 部门
         */
        public Experience {
            company = company == null ? "" : company;
            title = title == null ? "" : title;
            location = location == null ? "" : location;
            time = time == null ? "" : time;
            bullets = bullets == null ? List.of() : List.copyOf(bullets);
            department = department == null ? "" : department;
        }
    }

    /**
     * 项目经历。
     *
     * @param name      项目名
     * @param time      时间段
     * @param summary   项目简介（一两句，非成果要点）
     * @param techStack 技术栈一行，如 {@code Java 21 / Spring Boot / Redis}
     * @param bullets   成果要点（不要再写技术栈/简介）
     */
    public record Project(
            String name,
            String time,
            String summary,
            String techStack,
            List<String> bullets) {

        /**
         * @param name      项目名
         * @param time      时间
         * @param summary   简介
         * @param techStack 技术栈
         * @param bullets   要点
         */
        public Project {
            name = name == null ? "" : name;
            time = time == null ? "" : time;
            summary = summary == null ? "" : summary;
            techStack = techStack == null ? "" : techStack;
            bullets = bullets == null ? List.of() : List.copyOf(bullets);
        }

        /**
         * 仅要点时的简写，简介与技术栈为空。
         *
         * @param name    项目名
         * @param time    时间
         * @param bullets 要点
         */
        public Project(String name, String time, List<String> bullets) {
            this(name, time, "", "", bullets);
        }
    }
}
