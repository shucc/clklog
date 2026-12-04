import Layout from "@/layout";

const sqlQueryRouter = {
  path: "/sqlQuery",
  component: Layout,
  redirect: "/sqlQuery/index",
  name: "sqlQuery",
  alwaysShow: true,
  meta: {
    title: "自定义SQL查询",
    icon: "morefunc"
  },
  children: [
    {
      path: "index",
      component: () => import("@/views/sql-query/index"),
      name: "sqlQueryIndex",
      meta: { title: "自定义SQL查询", icon: "" }
    }
  ]
};

export default sqlQueryRouter;
