<template>
  <div class="app-container goods-page">
    <div class="filter-card" v-show="showSearch">
    <el-form :model="queryParams" ref="queryForm" size="small" :inline="true" label-width="80px" class="goods-search-form">
      <div class="search-primary">
        <el-form-item label="快捷搜索" class="keyword-item">
          <el-input
            v-model="searchKeyword"
            placeholder="商品名称 / 标签 / 简介"
            clearable
            style="width: 280px"
            @keyup.enter.native="handleQuery"
            @input="debouncedQuery"
            @clear="handleQuery"
          >
            <el-button slot="append" icon="el-icon-search" @click="handleQuery"></el-button>
          </el-input>
        </el-form-item>
        <el-form-item label="商品类型" prop="goodsType">
          <el-select v-model="queryParams.goodsType" placeholder="请选择商品类型" clearable style="width: 140px" @change="handleQuery">
            <el-option v-for="dict in dict.type.goods_type" :key="dict.value" :label="dict.label" :value="dict.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品状态" prop="status">
          <el-select v-model="queryParams.status" placeholder="请选择商品状态" clearable style="width: 140px" @change="handleQuery">
            <el-option v-for="dict in dict.type.goods_status" :key="dict.value" :label="dict.label" :value="dict.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="首页热推" prop="isHot">
          <el-select v-model="queryParams.isHot" placeholder="是否首页热门" clearable style="width: 140px" @change="handleQuery">
            <el-option v-for="dict in dict.type.common_is_not" :key="dict.value" :label="dict.label" :value="dict.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" icon="el-icon-search" size="mini" @click="handleQuery">搜索</el-button>
          <el-button icon="el-icon-refresh" size="mini" @click="resetQuery">重置</el-button>
          <el-button type="text" size="mini" @click="showAdvancedSearch = !showAdvancedSearch">
            {{ showAdvancedSearch ? '收起筛选' : '更多筛选' }}
            <i :class="showAdvancedSearch ? 'el-icon-arrow-up' : 'el-icon-arrow-down'"></i>
          </el-button>
        </el-form-item>
      </div>
      <div v-show="showAdvancedSearch" class="search-advanced">
        <el-form-item label="所属分站" prop="deptId">
          <treeselect
            v-model="queryParams.deptId"
            :options="deptOptions"
            :normalizer="normalizerDept"
            placeholder="选择所属分站"
            style="width: 220px"
            @input="handleQuery"
          />
        </el-form-item>
        <el-form-item label="所属分类" prop="categoryId">
          <treeselect
            v-model="queryParams.categoryId"
            :options="app_goods_categoryOptions"
            :normalizer="normalizerCategory"
            placeholder="选择所属分类"
            style="width: 220px"
            @input="handleQuery"
          />
        </el-form-item>
        <el-form-item label="商品名称" prop="goodsName">
          <el-input v-model="queryParams.goodsName" placeholder="请输入商品名称" clearable @keyup.enter.native="handleQuery" />
        </el-form-item>
        <el-form-item label="商品标签" prop="tags">
          <el-input v-model="queryParams.tags" placeholder="请输入商品标签" clearable @keyup.enter.native="handleQuery" />
        </el-form-item>
      </div>
      <div v-if="activeFilterTags.length" class="active-filters">
        <span class="filter-label">当前筛选：</span>
        <el-tag
          v-for="tag in activeFilterTags"
          :key="tag.key"
          size="mini"
          closable
          @close="clearFilterTag(tag.key)"
        >{{ tag.label }}</el-tag>
      </div>
    </el-form>
    </div>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5"><el-button type="primary" plain icon="el-icon-magic-stick" size="mini" @click="openAI()">AI 助手</el-button></el-col>
      <el-col :span="1.5">
        <el-button type="primary" plain icon="el-icon-plus" size="mini" @click="handleAdd"
                   v-hasPermi="['system:app_goods:add']">新增</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button type="success" plain icon="el-icon-edit" size="mini" :disabled="single" @click="handleUpdate"
                   v-hasPermi="['system:app_goods:edit']">修改</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button type="danger" plain icon="el-icon-delete" size="mini" :disabled="multiple" @click="handleDelete"
                   v-hasPermi="['system:app_goods:remove']">删除</el-button>
      </el-col>
      <el-col :span="1.5">
        <el-button type="warning" plain icon="el-icon-download" size="mini" @click="handleExport"
                   v-hasPermi="['system:app_goods:export']">导出</el-button>
      </el-col>
      <right-toolbar :showSearch.sync="showSearch" @queryTable="getList"></right-toolbar>
    </el-row>

    <el-table
      ref="goodsTable"
      v-loading="loading"
      :data="app_goodsList"
      row-key="goodsId"
      :default-sort="defaultSort"
      @selection-change="handleSelectionChange"
      @sort-change="handleSortChange"
      :fit="true"
      class="listing-desktop" style="width: 100%"

    >
      <el-table-column type="selection" width="45" align="center" />
      <el-table-column label="商品" min-width="250"><template slot-scope="{row}"><div class="listing-identity"><image-preview :src="row.goodsCover" :width="48" :height="48"/><div><strong>{{ row.goodsName }}</strong><small>{{ typeLabel(row.goodsType) }} · {{ categoryLabel(row.categoryId) }} · {{ row.deptName || '未分配站点' }}</small></div></div></template></el-table-column>
      <el-table-column label="价格" width="145" prop="price" sortable="custom"><template slot-scope="{row}"><strong>¥{{ row.price }}</strong><small class="listing-secondary">会员 ¥{{ row.vipPrice == null ? row.price : row.vipPrice }} / {{ row.unit || '份' }}</small></template></el-table-column>
      <el-table-column label="库存" width="90"><template slot-scope="{row}">{{ row.isSku === 1 ? '按规格' : row.stock == null ? '—' : row.stock }}</template></el-table-column>
      <el-table-column label="上架状态" width="100"><template slot-scope="{row}"><el-tag size="small" :type="String(row.status) === '1' ? 'success' : 'info'">{{ publicationLabel(row.status) }}</el-tag></template></el-table-column>
      <el-table-column label="报名状态" width="112">
        <template slot-scope="{row}"><education-signup-status :row="row" :disabled="educationSignupBusy !== null" @change="setEducationSignup(row, $event)" /></template>
      </el-table-column>
      <el-table-column label="操作" width="280" align="center" class-name="listing-row-actions">
        <template slot-scope="{row}">
          <el-button type="text" size="mini" @click="handlePreview(row)">预览</el-button>
          <el-button type="text" size="mini" @click="openAI(row)" v-hasPermi="['system:app_goods:edit']">AI</el-button>
          <el-button type="text" size="mini" @click="handleUpdate(row)" v-hasPermi="['system:app_goods:edit']">编辑</el-button>
          <el-button v-if="canCopy" type="text" size="mini" :disabled="editorLoading" @click="handleCopy(row)">复制</el-button>
          <el-button size="mini" :type="String(row.status) === '1' ? 'default' : 'primary'" :loading="publicationBusy === row.goodsId" :disabled="publicationBusy !== null" @click="togglePublication(row)" v-hasPermi="['system:app_goods:edit']">{{ String(row.status) === '1' ? '下架' : '上架' }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div v-loading="loading" class="listing-mobile">
      <article v-for="row in app_goodsList" :key="row.goodsId" class="listing-mobile-card">
        <div class="listing-mobile-heading">
          <strong>{{ row.goodsName }}</strong>
          <el-tag size="mini" :type="String(row.status) === '1' ? 'success' : 'info'">{{ publicationLabel(row.status) }}</el-tag>
        </div>
        <p>{{ typeLabel(row.goodsType) }} · {{ categoryLabel(row.categoryId) }}</p>
        <p>¥{{ row.price }} / {{ row.unit || '份' }} · 库存 {{ row.isSku === 1 ? '按规格' : row.stock }}</p>
        <div v-if="row.goodsType === 'education'" class="listing-mobile-signup">
          <span>报名状态</span>
          <education-signup-status :row="row" :disabled="educationSignupBusy !== null" @change="setEducationSignup(row, $event)" />
        </div>
        <div class="listing-mobile-actions">
          <el-button size="mini" @click="handlePreview(row)">预览</el-button>
          <el-button size="mini" @click="openAI(row)" v-hasPermi="['system:app_goods:edit']">AI</el-button>
          <el-button size="mini" @click="handleUpdate(row)" v-hasPermi="['system:app_goods:edit']">编辑</el-button>
          <el-button v-if="canCopy" size="mini" :disabled="editorLoading" @click="handleCopy(row)">复制</el-button>
          <el-button size="mini" type="primary" :disabled="publicationBusy !== null" @click="togglePublication(row)" v-hasPermi="['system:app_goods:edit']">{{ String(row.status) === '1' ? '下架' : '上架' }}</el-button>
        </div>
      </article>
      <el-empty v-if="!loading && !app_goodsList.length" description="没有符合条件的商品" />
    </div>
    <pagination v-show="total > 0" :total="total" :page.sync="queryParams.pageNum" :limit.sync="queryParams.pageSize"
                @pagination="getList" />

    <listing-preview :visible.sync="previewVisible" :confirmable="previewConfirmable" :busy="saving" :name="form.goodsName" :cover="form.goodsCover" :status="form.status" :rows="previewRows" :sections="previewSections" @confirm="commitForm" />
    <!-- 添加或修改商品对话框 -->
    <el-dialog :title="title" :visible.sync="open" width="900px" custom-class="listing-editor" append-to-body destroy-on-close :before-close="requestEditorClose" :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving">
      <el-form ref="form" :model="form" :rules="rules" label-width="100px"><el-tabs v-model="editSection"><el-tab-pane label="基本信息" name="basic">
        <!--        <el-form-item label="祖级分类" prop="categoryIds">-->
        <!--          <el-input v-model="form.categoryIds" placeholder="请输入祖级分类" />-->
        <!--        </el-form-item>-->
        <!--        <el-form-item label="所属分站" prop="deptId">-->
        <!--          <el-input v-model="form.deptId" placeholder="请输入所属 分站" />-->
        <!--        </el-form-item>-->
        <!--        <el-row>-->
        <el-form-item label="所属分站" prop="deptId">
          <treeselect v-model="form.deptId" :options="deptOptions" :normalizer="normalizerDept" placeholder="选择所属分站" />
        </el-form-item>
        <el-form-item label="所属分类" prop="categoryId">
          <treeselect v-model="form.categoryId" :options="app_goods_categoryOptions" :normalizer="normalizerCategory"
                      placeholder="请选择所属分类" />
        </el-form-item>
        <el-form-item label="商品名称" prop="goodsName">
          <el-input v-model="form.goodsName" placeholder="请输入商品名称" />
        </el-form-item>
        <el-form-item label="封面图片" prop="goodsCover">
          <image-upload v-model="form.goodsCover" />
        </el-form-item>
        <el-form-item label="轮播图" prop="goodsImages">
          <image-upload v-model="form.goodsImages" />
        </el-form-item>
        <el-form-item label="商品简介" prop="description">
          <el-input v-model="form.description" type="textarea" :placeholder="isEducationGoods ? '一句话介绍这门课' : '请输入内容'" />
        </el-form-item>
        <el-form-item label="商品标签" prop="tags">
          <el-input v-model="form.tags" type="textarea" placeholder="请输入内容" />
        </el-form-item>
        <el-form-item label="商品类型" prop="goodsType">
          <el-radio-group v-model="form.goodsType">
            <el-radio v-for="dict in dict.type.goods_type" :key="dict.value"
                      :label="dict.value">{{ dict.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        </el-tab-pane><el-tab-pane label="价格与报名" name="pricing">
        <el-form-item v-if="!isEducationGoods" label="是否多规格" prop="isSku">
          <el-radio-group v-model="form.isSku">
            <el-radio v-for="dict in dict.type.common_is_not" :key="dict.value"
                      :label="parseInt(dict.value)">{{ dict.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <!-- 多规格编辑处-start -->
        <!--
        获取当前商品的规格列表、新增规格、删除规格
        获取当前规格的选项列表、新增选项、删除选项
        获取当前商品的规格选项组合列表、新增规格选项组合、删除规格选项组合
        -->
        <el-form-item v-if="form.isSku === 1 && !isEducationGoods" label="起始价格" prop="price">
          <el-input v-model="form.price" placeholder="请输入起始价格" />
        </el-form-item>
        <el-alert v-if="false" title="多规格配置,在创建商品后进行详细配置" style="margin-bottom: 20px;" type="success" :closable="false">
        </el-alert>

        <!-- 多规格编辑处-end -->

        <!-- 单规格编辑处-start -->
        <el-card v-if="isSingleSku" style="margin-bottom: 20px;">
          <el-form-item label="价格" prop="price" required>
            <el-input :value="form.price" @input="handlePriceInput" placeholder="请输入大于 0 的价格" />
          </el-form-item>
          <el-form-item label="会员价格" prop="vipPrice">
            <el-input :value="form.vipPrice" @input="handleVipPriceInput" placeholder="留空则默认与价格一致" />
            <div class="el-form-item__tip">默认与价格同步，也可单独设置。</div>
          </el-form-item>
          <el-form-item label="单位" prop="unit">
            <el-input v-model="form.unit" :placeholder="isEducationGoods ? '如：期' : '请输入单位'" />
          </el-form-item>
          <!--        <el-form-item label="规格说明" prop="specifications">-->
          <!--          <el-input v-model="form.specifications" placeholder="请输入规格说明" />-->
          <!--        </el-form-item>-->
          <el-form-item label="库存" prop="stock">
            <el-input v-model="form.stock" placeholder="请输入库存" />
          </el-form-item>
        </el-card>
        <!-- 单规格编辑处-end -->
        <el-card v-if="isEducationGoods && form.educationExt" style="margin-bottom: 20px;">
          <div slot="header"><span>课程信息</span></div>
          <el-row :gutter="20">
            <el-col :span="12">
              <el-form-item label="上课时间">
                <el-input v-model="form.educationExt.courseTime" placeholder="如：周一 09:00-10:30" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="授课地点">
                <el-input v-model="form.educationExt.coursePlace" placeholder="请输入授课地点" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="授课老师">
                <el-input v-model="form.educationExt.teacherName" placeholder="请输入授课老师" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="课次">
                <el-input v-model.number="form.educationExt.lessonCount" type="number" placeholder="如：10" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="班级上限" required>
                <el-input v-model.number="form.educationExt.classSizeMax" type="number" placeholder="请填写实际可报名人数" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="开班下限">
                <el-input v-model.number="form.educationExt.classSizeMin" type="number" placeholder="选填，须不超过班级上限" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="开课日期">
                <el-date-picker v-model="form.educationExt.startDate" type="date" value-format="yyyy-MM-dd" placeholder="选择开课日期" style="width: 100%;" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="报名开始">
                <el-date-picker v-model="form.educationExt.signupStart" type="date" value-format="yyyy-MM-dd" placeholder="选择报名开始日期" style="width: 100%;" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="报名截止">
                <el-date-picker v-model="form.educationExt.signupEnd" type="date" value-format="yyyy-MM-dd" placeholder="选择报名截止日期" style="width: 100%;" />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="咨询电话">
                <el-input v-model="form.educationExt.consultPhone" placeholder="请输入咨询电话" />
              </el-form-item>
            </el-col>
            <el-col :span="24">
              <el-form-item label="材料备注">
                <el-input v-model="form.educationExt.materialNote" type="textarea" placeholder="如：需自备水彩颜料、画笔等" />
              </el-form-item>
            </el-col>
          </el-row>
        </el-card>
        <!--        <el-form-item label="是否置顶" prop="isTop">-->
        <!--          <el-radio-group v-model="form.isTop">-->
        <!--            <el-radio-->
        <!--              v-for="dict in dict.type.common_is_not"-->
        <!--              :key="dict.value"-->
        <!--              :label="parseInt(dict.value)"-->
        <!--            >{{dict.label}}</el-radio>-->
        <!--          </el-radio-group>-->
        <!--        </el-form-item>-->
        <el-card class="box-card" style="margin-top: 20px;" v-if="form.isSku === 1 && !isEducationGoods">
          <div slot="header" class="sku-card-header">
            <span>规格管理</span>
            <el-button type="primary" size="mini" @click="handleAddSku">
              添加规格
            </el-button>
          </div>

          <travel-sku-table v-if="isTravelSkuEditor" :skus="skuList" @move="moveSku"
                            @edit="handleEditSku" @options="handleManageOptions" @remove="removeSku" />
          <el-table
            v-else
            :data="skuTreeData"
            border
            style="width: 100%"
            row-key="skuId"
            :tree-props="{children: 'children', hasChildren: 'hasChildren'}">
            <el-table-column prop="skuName" label="规格名称" width="150">
              <template slot-scope="scope">
                <span :style="{ paddingLeft: (scope.row.level || 0) * 20 + 'px' }">
                  {{ scope.row.skuName }}
                </span>
              </template>
            </el-table-column>
            <el-table-column prop="skuType" label="类型" width="80">
              <template slot-scope="scope">
                <el-tag v-if="scope.row.skuType === '200'">标准</el-tag>
                <el-tag v-else-if="scope.row.skuType === '201'">自选</el-tag>
                <el-tag v-else type="success">组合</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="price" label="售价" width="80"></el-table-column>
            <el-table-column prop="stock" label="库存" width="80"></el-table-column>
            <el-table-column prop="stockUnit" label="库存单位" width="80"></el-table-column>
            <el-table-column prop="skuCode" label="编码" width="120"></el-table-column>
            <el-table-column prop="status" label="状态" width="80">
              <template slot-scope="scope">
                <el-tag v-if="isSkuStatusEnabled(scope.row.status)" type="success">启用</el-tag>
                <el-tag v-else type="danger">停用</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="180">
              <template slot-scope="scope">
                <el-button size="mini" @click="handleEditSku(scope.row)">编辑</el-button>
                <el-button size="mini" @click="handleManageOptions(scope.row)">属性</el-button>
                <el-button size="mini" type="danger" @click="removeSku(scope.row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
        </el-tab-pane><el-tab-pane label="详细内容" name="content">
        <el-form-item label="是否首页热门" prop="isHot">
          <el-radio-group v-model="form.isHot">
            <el-radio v-for="dict in dict.type.common_is_not" :key="dict.value"
                      :label="parseInt(dict.value)">{{ dict.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <!--        <el-form-item label="分类属性id集合" prop="attrIds">-->
        <!--          <el-input v-model="form.attrIds" type="textarea" placeholder="请输入内容" />-->
        <!--        </el-form-item>-->
        <!--        <el-form-item label="分类属性值集合" prop="attrValues">-->
        <!--          <el-input v-model="form.attrValues" type="textarea" placeholder="请输入内容" />-->
        <!--        </el-form-item>-->
        <el-form-item label="推荐奖励类型" prop="awardType">
          <el-radio-group v-model="form.awardType">
            <el-radio v-for="dict in dict.type.award_type" :key="dict.value"
                      :label="dict.value">{{ dict.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.awardType === '2'" label="父级奖励（%）" prop="awardParentRatio">
          <el-input v-model="form.awardParentRatio" placeholder="请输入父级奖励百分比" />
        </el-form-item>
        <el-form-item v-if="form.awardType === '2'" label="祖级奖励（%）" prop="awardGrandParentRatio">
          <el-input v-model="form.awardGrandParentRatio" placeholder="请输入祖级奖励百分比" />
        </el-form-item>
        <el-form-item v-if="form.awardType === '3'" label="父级奖励（元）" prop="awardParentRatio">
          <el-input v-model="form.awardParentRatio" placeholder="请输入父级奖励金额" />
        </el-form-item>
        <el-form-item v-if="form.awardType === '3'" label="祖级奖励（元）" prop="awardGrandParentRatio">
          <el-input v-model="form.awardGrandParentRatio" placeholder="请输入祖级奖励金额" />
        </el-form-item>
        <el-form-item label="奖励金币" prop="awardGolden">
          <el-input v-model="form.awardGolden" placeholder="请输入奖励金币" />
        </el-form-item>
        <el-form-item :label="isEducationGoods ? '补充介绍' : '商品内容'">
          <div v-if="isEducationGoods" class="el-form-item__tip">时间、地点、人数填在「价格与报名」。</div>
          <editor v-model="form.content" :min-height="192" />
        </el-form-item>
        <!-- 商品特色 -->
        <!-- 商品特色 -->
        <el-form-item :label="isEducationGoods ? '课程栏目' : '商品特色'" v-if="showFeatureSection">
          <div v-if="featureTabs.length === 0" style="margin-bottom: 15px;">
            <el-button size="small" @click="showAddFeatureDialog = true" icon="el-icon-plus">
              添加第一个商品特色
            </el-button>
          </div>

          <el-tabs v-else type="border-card" v-model="activeFeatureTab">
            <el-tab-pane
              v-for="feature in featureTabs"
              :key="feature.key"
              :label="feature.label"
              :name="feature.key">
              <div class="feature-header">
                <el-button
                  size="mini"
                  type="danger"
                  @click="removeFeatureTab(feature.key)"
                  icon="el-icon-delete">
                  删除
                </el-button>
              </div>
              <editor v-model="form.features[feature.key]" :min-height="192"/>
            </el-tab-pane>

            <div class="add-feature-tab">
              <el-button size="mini" @click="showAddFeatureDialog = true">
                <i class="el-icon-plus"></i> 添加特色
              </el-button>
            </div>
          </el-tabs>
        </el-form-item>

        <el-form-item v-if="form.goodsType === 'online'" label="运费" prop="expressFee">
          <el-input v-model="form.expressFee" placeholder="请输入运费" />
        </el-form-item>
        <el-form-item v-if="form.goodsType === 'online'" label="重量(克)" prop="weight">
          <el-input v-model="form.weight" placeholder="请输入重量(克)" />
        </el-form-item>
        </el-tab-pane><el-tab-pane label="其他设置" name="other">
        <el-form-item label="阅读次数" prop="viewCount">
          <el-input v-model="form.viewCount" placeholder="请输入阅读次数" />
        </el-form-item>
        <el-form-item label="销量" prop="saleCount">
          <el-input v-model="form.saleCount" placeholder="请输入销量" />
        </el-form-item>
        </el-tab-pane></el-tabs>
      </el-form>
      <div slot="footer" class="dialog-footer editor-actions"><el-radio-group v-model="form.status" size="small"><el-radio-button label="0">暂不上架</el-radio-button><el-radio-button label="1">上架</el-radio-button></el-radio-group><div><el-button :disabled="saving" @click="requestEditorClose">取消</el-button><el-button type="primary" :loading="saving" @click="preparePreview">预览并保存</el-button></div></div>
    </el-dialog>
    <el-dialog title="有未保存的修改" :visible.sync="closePromptVisible" width="min(420px, 94vw)" append-to-body :close-on-click-modal="false" @opened="$refs.keepEditing.$el.focus()">
      <div>关闭前要保存本次修改吗？</div>
      <div slot="footer">
        <el-button ref="keepEditing" size="small" @click="closePromptVisible = false">继续编辑</el-button>
        <el-button size="small" type="danger" plain @click="discardEditorChanges">不保存关闭</el-button>
        <el-button size="small" type="primary" @click="previewEditorChanges">预览并保存</el-button>
      </div>
    </el-dialog>
    <el-dialog title="添加商品特色" :visible.sync="showAddFeatureDialog" width="400px">
      <!-- 修改表单绑定 -->
      <el-form ref="featureForm" :model="featureFormData" :rules="featureRules">
        <el-form-item label="选择特色" prop="selectedFeature">
          <el-select
            v-model="featureFormData.selectedFeature"
            placeholder="请选择商品特色"
            style="width: 100%"
            @change="handleFeatureSelect">
            <el-option
              v-for="item in featureOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value">
            </el-option>
          </el-select>
        </el-form-item>
      </el-form>
      <div slot="footer">
        <el-button @click="cancelFeature">取消</el-button>
        <el-button type="primary" @click="addFeatureTab">确定</el-button>
      </div>
    </el-dialog>
    <!-- SKU编辑对话框 -->
    <el-dialog :title="skuDialogTitle" :visible.sync="skuDialogVisible" width="600px"
               :custom-class="isTravelSkuEditor ? 'travel-sku-dialog' : ''">
      <el-form ref="skuForm" :model="currentSku" :rules="skuRules" label-width="100px">
        <el-form-item label="父级规格" prop="parSkuId">
          <el-select v-model="currentSku.parSkuId" placeholder="请选择父级规格" clearable>
            <el-option
              v-for="sku in parentSkuOptions"
              :key="sku.skuId"
              :label="sku.skuName"
              :value="sku.skuId">
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item v-if="!editingTravelSku" label="规格名称" prop="skuName">
          <el-input v-model="currentSku.skuName" placeholder="请输入规格名称"/>
        </el-form-item>
        <el-form-item label="规格类型" prop="skuType">
          <el-radio-group v-model="currentSku.skuType">
            <el-radio label="200">标准</el-radio>
            <el-radio label="201">自选</el-radio>
            <el-radio label="202">组合</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="规格编码" prop="skuCode">
          <el-input v-model="currentSku.skuCode" placeholder="请输入规格编码"/>
        </el-form-item>
        <el-form-item v-if="!editingTravelSku" label="售价" prop="price">
          <el-input v-model="currentSku.price" placeholder="请输入售价">
            <template slot="append">元</template>
          </el-input>
        </el-form-item>
        <el-form-item v-if="!editingTravelSku" label="库存" prop="stock">
          <el-input v-model="currentSku.stock" placeholder="请输入库存数量"/>
        </el-form-item>
        <el-form-item v-if="!editingTravelSku" label="库存单位" prop="stockUnit">
          <el-input v-model="currentSku.stockUnit" placeholder="请输入库存单位"/>
        </el-form-item>
        <el-form-item v-if="!isTravelSkuEditor" label="排序" prop="sortOrder">
          <el-input-number v-model="currentSku.sortOrder" :min="1"/>
        </el-form-item>
        <el-form-item v-if="isTravelSkuEditor" label="有效期开始" prop="validTime">
          <el-date-picker v-model="currentSku.validTime" type="datetime" value-format="yyyy-MM-dd HH:mm:ss"
                          placeholder="不限" @change="setSkuValidity('clearValidTime', $event)" />
        </el-form-item>
        <el-form-item v-if="isTravelSkuEditor" label="有效期结束" prop="invalidTime">
          <el-date-picker v-model="currentSku.invalidTime" type="datetime" value-format="yyyy-MM-dd HH:mm:ss"
                          placeholder="不限" @change="setSkuValidity('clearInvalidTime', $event)" />
        </el-form-item>
        <el-form-item v-if="!editingTravelSku" label="状态" prop="status">
          <el-switch
            v-model="currentSku.status"
            active-value="1"
            inactive-value="0"
            active-text="启用"
            inactive-text="停用">
          </el-switch>
        </el-form-item>
      </el-form>
      <div slot="footer">
        <el-button @click="skuDialogVisible = false">取 消</el-button>
        <el-button type="primary" @click="addSkuToList">确 定</el-button>
      </div>
    </el-dialog>

    <!-- SKU属性选项管理对话框 -->
    <el-dialog title="规格属性管理" :visible.sync="optionDialogVisible" width="800px" :before-close="handleOptionDialogClose"
               :custom-class="isTravelSkuEditor ? 'travel-sku-dialog' : ''">
      <div slot="title">
        规格属性管理 - {{ currentSku.skuName }}
      </div>

      <el-button type="primary" size="mini" @click="handleAddOption" style="margin-bottom: 15px;">
        添加属性选项
      </el-button>

      <el-table :data="currentSku.options" border style="width: 100%">
        <el-table-column prop="optionName" label="属性名称" width="120"></el-table-column>
        <el-table-column prop="optionType" label="属性类型" width="100">
          <template slot-scope="scope">
            <el-tag v-if="scope.row.optionType === '301'">单价</el-tag>
            <el-tag v-else-if="scope.row.optionType === '302'">总价</el-tag>
            <el-tag v-else-if="scope.row.optionType === '303'">数量</el-tag>
            <el-tag v-else-if="scope.row.optionType === '304'">文本</el-tag>
            <el-tag v-else-if="scope.row.optionType === '305'">图片</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="optionValue" label="选项值" width="100">
          <template slot-scope="scope">
            <!-- 当选项类型为图片(305)时显示图片预览 -->
            <div v-if="scope.row.optionType === '305'">
              <image-preview
                :src="scope.row.optionValue"
                :width="50"
                :height="50"
                v-if="scope.row.optionValue"
              />
              <span v-else>无图片</span>
            </div>
            <!-- 其他类型时显示文本值 -->
            <span v-else>{{ scope.row.optionValue }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="optionValueUnit" label="单位" width="80">
        </el-table-column>
        <el-table-column prop="optionSort" label="顺序号" width="80"></el-table-column>
        <el-table-column prop="skuSeqNo" label="规格编号" width="80"></el-table-column>
        <el-table-column label="操作" width="150">
          <template slot-scope="scope">
            <el-button size="mini" @click="handleEditOption(scope.row)">编辑</el-button>
            <el-button size="mini" type="danger" @click="removeOption(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div slot="footer">
        <el-button @click="optionDialogVisible = false">关 闭</el-button>
      </div>
    </el-dialog>

    <!-- 属性选项编辑对话框 -->
    <el-dialog :title="optionDialogTitle" :visible.sync="optionEditDialogVisible" width="500px"
               :custom-class="isTravelSkuEditor ? 'travel-sku-dialog' : ''">
      <el-form ref="optionForm" :model="currentOption" :rules="optionRules" label-width="100px">
        <el-form-item label="选项名称" prop="optionName">
          <el-input v-model="currentOption.optionName" placeholder="请输入选项名称"/>
        </el-form-item>
        <el-form-item label="选项类型" prop="optionType">
          <el-select v-model="currentOption.optionType" placeholder="请选择选项类型">
            <el-option label="单价" value="301"></el-option>
            <el-option label="总价" value="302"></el-option>
            <el-option label="数量" value="303"></el-option>
            <el-option label="文本" value="304"></el-option>
            <el-option label="图片" value="305"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="选项值" prop="optionValue">
          <div v-if="currentOption.optionType === '305'">
            <image-upload
              v-model="currentOption.optionValue"
              :limit="1"
            />
            <div class="tip-text">请上传图片文件</div>
          </div>
          <el-input
            v-else
            v-model="currentOption.optionValue"
            placeholder="请输入选项值"
          />
          <div
            v-if="currentOption.optionType === '301' || currentOption.optionType === '302' || currentOption.optionType === '303'"
            class="tip-text"
          >
            请输入数值
          </div>
          <div
            v-else-if="currentOption.optionType === '304'"
            class="tip-text"
          >
            请输入文本内容
          </div>
        </el-form-item>
        <el-form-item label="单位" prop="optionValueUnit">
          <el-input v-model="currentOption.optionValueUnit" placeholder="请输入单位"/>
        </el-form-item>
        <el-form-item label="顺序号" prop="optionSort">
          <el-input-number v-model="currentOption.optionSort" :min="1" placeholder="请输入顺序号"/>
        </el-form-item>
        <el-form-item label="规格编号" prop="skuSeqNo">
          <el-input-number v-model="currentOption.skuSeqNo" :min="0" placeholder="请输入规格编号"/>
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-switch
            v-model="currentOption.status"
            active-value="1"
            inactive-value="0"
            active-text="启用"
            inactive-text="停用">
          </el-switch>
        </el-form-item>
      </el-form>
      <div slot="footer">
        <el-button @click="optionEditDialogVisible = false">取 消</el-button>
        <el-button type="primary" @click="addOptionToCurrentSku">确 定</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script>
import { exportQuery } from '@/utils/guanjia.mjs'
import { listApp_goods, getApp_goods, delApp_goods, addApp_goods, updateApp_goods, changeGoodsPublication, changeEducationSignup } from "@/api/system/app_goods";
import { createListingCopy, submitListingCopy } from '@/utils/listing-copy.mjs'
import { defaultVipPrice, goodsPricingError, isPositivePrice, isSingleSkuGoods } from '@/utils/goods-pricing.mjs'
import ListingPreview from '@/components/ListingPreview'
import EducationSignupStatus from './EducationSignupStatus.vue'
import TravelSkuTable from './TravelSkuTable.vue'
import { reorderTravelSkus, travelSkuRows, travelSkuValidation } from './travel-sku.mjs'
import { publicationIssues, publicationLabel, treeLabel, isNewPublication } from '@/utils/listing-operations.mjs'
import '@/assets/styles/listing-operations.css'
import Treeselect from "@riophae/vue-treeselect";
import "@riophae/vue-treeselect/dist/vue-treeselect.css";
import { listApp_goods_category } from "@/api/system/app_goods_category";
import { listDept } from "@/api/system/dept";
const hotelFeatureLabelMap = {
  'basic': '基本特色',
  'food': '餐饮',
  'traffic': '交通',
  'entertainment': '娱乐',
  'attractions': '周边景点',
  'medical': '医疗',
  'shopping': '购物',
  'policy': '政策'
};
const educationFeatureLabelMap = {
  'course_content': '课程内容',
  'signup_info': '报名信息',
  'signup_notice': '报名须知'
};
export default {
  name: "App_goods",
  dicts: ['common_is_not', 'award_type', 'goods_status', 'goods_type'],
  components: {
    Treeselect, ListingPreview, EducationSignupStatus, TravelSkuTable
  },
  data() {
    return {
      initialPublicationStatus: '0', editSection: 'basic', previewVisible: false, previewConfirmable: false, saving: false, publicationBusy: null, educationSignupBusy: null,
      editorBaseline: null,
      editorLoading: false, copyMode: false,
      closePromptVisible: false,
      goodsId: null,
      goodsInfo: {},
      skuList: [],
      removedSkuIds: [],
      parentSkuOptions: [], // 确保初始化
      // SKU编辑对话框
      skuDialogVisible: false,
      skuDialogTitle: '',
      // 当前编辑的SKU
      currentSku: {
        skuId: null,
        goodsId: null,
        skuName: '',
        skuType: '201',
        skuCode: '',
        parSkuId: 0,
        price: '',        // 售价
        stock: '',        // 库存
        stockUnit: '',    // 库存单位
        sortOrder: 1,
        status: '1',
        validTime: null,
        invalidTime: null,
        options: [] // SKU属性选项，确保初始化为空数组
      },
      skuRules: {
        skuName: [{ required: true, message: '规格名称不能为空', trigger: 'blur' }],
        skuType: [{ required: true, message: '规格类型不能为空', trigger: 'change' }],
        price: [{ required: true, message: '售价不能为空', trigger: 'blur' }],
        stock: [{ required: true, message: '库存不能为空', trigger: 'blur' }],
        stockUnit: [{ required: true, message: '库存单位不能为空', trigger: 'blur' }]
      },
      // 属性选项管理对话框
      optionDialogVisible: false,
      // SKU属性选项
      skuOptions: [],

      // 属性选项编辑对话框
      optionEditDialogVisible: false,
      optionDialogTitle: '',
      currentOption: {
        optionId: null,
        goodsId: null,
        skuId: null,
        optionType: '',
        optionName: '',
        optionValue: '',
        optionValueUnit: '',  // 单位改为输入框
        optionSort: 1,         // 添加顺序号
        status: '1',
        skuSeqNo: 1
      },
      optionRules: {
        optionName: [{ required: true, message: '选项名称不能为空', trigger: 'blur' }],
        optionType: [{ required: true, message: '选项类型不能为空', trigger: 'change' }],
        skuSeqNo: [{ required: true, message: '规格编号不能为空', trigger: 'blur' }]
      },
      // 遮罩层
      loading: true,
      // 选中数组
      ids: [],
      // 非单个禁用
      single: true,
      // 非多个禁用
      multiple: true,
      // 显示搜索条件
      showSearch: true,
      activeFeatureTab: '',
      // 总条数
      total: 0,
      // 商品表格数据
      app_goodsList: [],
      // 弹出层标题
      title: "",
      // 是否显示弹出层
      open: false,
      // 将 newFeature 改为下拉选择模式
      selectedFeature: '',// 初始值应为空字符串
      // 查询参数
      queryParams: {
        pageNum: 1,
        pageSize: 10,
        orderByColumn: 'goodsId',
        isAsc: 'descending',
        categoryId: null,
        deptId: null,
        goodsName: null,
        tags: null,
        stock: null,
        goodsType: null,
        isTop: null,
        isHot: null,
        isSku: null,
        awardType: null,
        status: null
      },
      searchKeyword: '',
      showAdvancedSearch: false,
      defaultSort: { prop: 'goodsId', order: 'descending' },
      debouncedQuery: null,
      // 表单参数
      form: {
        features: {}
      },
      vipPriceCustomized: false,
      // 特色标签页配置
      featureTabs: {},
      showAddFeatureDialog: false,
      newFeature: {
        name: '',
        key: ''
      },
      featureFormData: {
        selectedFeature: ''
      },
      featureRules: {
        selectedFeature: [{ required: true, message: '请选择商品特色', trigger: 'change' }]
      },
      // 表单校验
      rules: {
        categoryId: [
          { required: true, message: "所属分类不能为空", trigger: "change" }
        ],
        deptId: [
          { required: true, message: "所属分站不能为空", trigger: "blur" }
        ],
        goodsName: [
          { required: true, message: "商品名称不能为空", trigger: "blur" }
        ],
      },

      // 分站树选项
      deptOptions: [],
      // 商品分类树选项
      app_goods_categoryOptions: [],
    };
  },
  computed: {
    canCopy() { return this.$auth.hasPermiAnd(['system:app_goods:query', 'system:app_goods:add']) },
    previewRows() {
      const rows = [
        { label: '类型', value: this.typeLabel(this.form.goodsType) },
        { label: '站点', value: treeLabel(this.deptOptions, this.form.deptId) },
        { label: '分类', value: this.categoryLabel(this.form.categoryId) },
        { label: '价格', value: this.form.price == null ? '—' : `¥${this.form.price}` },
        { label: '会员价格', value: this.form.vipPrice == null ? '—' : `¥${this.form.vipPrice}` },
        { label: '库存 / 单位', value: `${this.form.stock == null ? '按规格' : this.form.stock} / ${this.form.unit || '份'}` },
        { label: '简介', value: this.form.description }, { label: '标签', value: this.form.tags }
      ]
      const ext = this.form.educationExt || {}
      const labels = { courseTime: '上课时间', coursePlace: '授课地点', teacherName: '授课老师', lessonCount: '课次', classSizeMax: '班级上限', classSizeMin: '开班下限', startDate: '开课日期', signupStart: '报名开始', signupEnd: '报名截止', consultPhone: '咨询电话', materialNote: '材料备注' }
      Object.keys(labels).forEach(key => { if (ext[key] != null && ext[key] !== '') rows.push({ label: labels[key], value: ext[key] }) })
      this.skuList.forEach((sku, index) => rows.push({ label: `规格 ${index + 1}`, value: `${sku.skuName || '未命名'} · ¥${sku.price} · 库存 ${sku.stock} · ${String(sku.status) === '1' ? '启用' : '停用'}` }))
      return rows
    },
    courseSections() {
      return Array.isArray(this.form.features)
        ? this.form.features.map(f => ({ id: f.sectionId, label: f.sectionName, content: f.content }))
        : Object.keys(this.form.features || {}).map(id => ({
          id, label: (this.featureTabs.find(tab => tab.key === id) || {}).label || this.getFeatureLabel(id), content: this.form.features[id]
        }))
    },
    previewSections() {
      const main = { label: this.isEducationGoods ? '补充介绍' : '商品内容', content: this.form.content }
      const sections = [main, ...this.courseSections]
      return this.isEducationGoods ? sections.filter(section => section.content && !/^<p>(?:<br\s*\/?>)?<\/p>$/.test(section.content.trim())) : sections
    },
    isEducationGoods() {
      return this.form.goodsType === 'education';
    },
    isSingleSku() {
      return isSingleSkuGoods(this.form)
    },
    isTravelSkuEditor() {
      return this.form.goodsType === 'hotel';
    },
    editingTravelSku() {
      return this.isTravelSkuEditor && Boolean(this.currentSku.skuId)
    },
    showFeatureSection() {
      return this.form.isSku === 1 || this.isEducationGoods;
    },
    featureOptions() {
      const labelMap = this.isEducationGoods ? educationFeatureLabelMap : hotelFeatureLabelMap;
      return Object.keys(labelMap).map(key => ({
        value: key,
        label: labelMap[key]
      }));
    },
    skuTreeData() {
      return this.buildSkuTree(this.skuList);
    },
    activeFilterTags() {
      const tags = []
      if (this.searchKeyword) {
        tags.push({ key: 'keyword', label: `关键词：${this.searchKeyword}` })
      }
      if (this.queryParams.goodsType) {
        const found = (this.dict.type.goods_type || []).find(item => item.value === this.queryParams.goodsType)
        tags.push({ key: 'goodsType', label: `类型：${found ? found.label : this.queryParams.goodsType}` })
      }
      if (this.queryParams.status) {
        const found = (this.dict.type.goods_status || []).find(item => item.value === this.queryParams.status)
        tags.push({ key: 'status', label: `状态：${found ? found.label : this.queryParams.status}` })
      }
      if (this.queryParams.isHot !== null && this.queryParams.isHot !== '') {
        const found = (this.dict.type.common_is_not || []).find(item => item.value == this.queryParams.isHot)
        tags.push({ key: 'isHot', label: `热推：${found ? found.label : this.queryParams.isHot}` })
      }
      if (this.queryParams.deptId) {
        tags.push({ key: 'deptId', label: `分站：${this.findTreeLabel(this.deptOptions, this.queryParams.deptId) || this.queryParams.deptId}` })
      }
      if (this.queryParams.categoryId) {
        tags.push({ key: 'categoryId', label: `分类：${this.findTreeLabel(this.app_goods_categoryOptions, this.queryParams.categoryId) || this.queryParams.categoryId}` })
      }
      if (this.queryParams.goodsName) {
        tags.push({ key: 'goodsName', label: `名称：${this.queryParams.goodsName}` })
      }
      if (this.queryParams.tags) {
        tags.push({ key: 'tags', label: `标签：${this.queryParams.tags}` })
      }
      return tags
    }
  },
  watch: {
    app_goodsList() {
      this.syncTableLayout()
    },
    'form.goodsType'(val) {
      if (val === 'education') this.applyEducationDefaults()
    }
  },
  created() {
    this.debouncedQuery = this.debounce(this.handleQuery, 400)
    this.getDeptTreeselect();
    this.getCategoryTreeselect();
    this.getList();
  },
  mounted() {
    this.syncTableLayout()
    this._resizeHandler = () => this.syncTableLayout()
    window.addEventListener('resize', this._resizeHandler)
  },
  beforeDestroy() {
    if (this._resizeHandler) {
      window.removeEventListener('resize', this._resizeHandler)
    }
  },
  methods: {
    openAI(row) { this.$root.$emit('guanjia:open', row ? { type: 'goods', id: row.goodsId, name: row.goodsName } : {}) },
    publicationLabel,
    typeLabel(type) { return ((this.dict.type.goods_type || []).find(item => item.value === type) || {}).label || '商品' },
    categoryLabel(id) { return treeLabel(this.app_goods_categoryOptions, id) || '未分类' },
    async handlePreview(row) {
      if (this.open || this.previewVisible || this.editorLoading) return
      this.editorLoading = true
      try {
        const response = await getApp_goods(row.goodsId)
        if (!response.data || this._isDestroyed) return
        this.form = response.data
        this.skuList = response.data.optionList || []
        this.previewConfirmable = false
        this.previewVisible = true
      } finally {
        this.editorLoading = false
      }
    },
    handlePriceInput(price) {
      this.$set(this.form, 'price', price)
      if (!this.vipPriceCustomized && isPositivePrice(price)) {
        this.$set(this.form, 'vipPrice', price)
      }
    },
    handleVipPriceInput(vipPrice) {
      this.$set(this.form, 'vipPrice', vipPrice)
      this.vipPriceCustomized = isPositivePrice(vipPrice) && Number(vipPrice) !== Number(this.form.price)
    },
    preparePricing() {
      const error = goodsPricingError(this.form)
      if (error) {
        this.previewVisible = false
        this.editSection = 'pricing'
        this.$modal.msgError(error)
        return false
      }
      if (this.isSingleSku) this.$set(this.form, 'vipPrice', defaultVipPrice(this.form.price, this.form.vipPrice))
      return true
    },
    preparePreview() {
      this.$refs.form.validate((valid, fields) => {
        if (!valid) {
          const field = Object.keys(fields || {})[0]
          const pricing = ['price', 'vipPrice', 'stock', 'unit', 'isSku']
          this.editSection = pricing.includes(field) ? 'pricing' : 'basic'
          if (field === 'price') this.preparePricing()
          return
        }
        if (!this.preparePricing()) return
        if (this.isTravelSkuEditor && this.form.isSku === 1) {
          const skuError = travelSkuValidation(this.skuList, this.form.optionList)
          if (skuError) {
            this.editSection = 'pricing'
            this.$modal.msgError(skuError)
            return
          }
        }
        if (isNewPublication(this.initialPublicationStatus, this.form.status)) {
          const issues = publicationIssues(this.form, 'goods', this.skuList)
          if (issues.length) { this.$message.warning(issues.join('；')); return }
        }
        this.previewConfirmable = true
        this.previewVisible = true
      })
    },
    async togglePublication(row) {
      if (this.publicationBusy !== null) return
      const status = String(row.status) === '1' ? '0' : '1'
      try {
        await this.$confirm(`${status === '1' ? '上架' : '下架'}「${row.goodsName}」？`, '商品上下架', { confirmButtonText: status === '1' ? '确认上架' : '确认下架', cancelButtonText: '取消', type: 'warning' })
        this.publicationBusy = row.goodsId
        await changeGoodsPublication(row.goodsId, { status, expectedStatus: row.status == null ? '' : String(row.status) })
        this.$message.success(status === '1' ? '已上架' : '已下架')
        this.getList()
      } catch (error) { /* API errors are displayed by the request interceptor. */ }
      finally { this.publicationBusy = null }
    },
    async setEducationSignup(row, ended) {
      if (this.educationSignupBusy !== null) return
      this.educationSignupBusy = row.goodsId
      try {
        const response = await changeEducationSignup(row.goodsId, ended)
        this.$message.success(response.msg || '报名状态已更新')
        await this.getList()
      } catch (error) { /* API errors are displayed by the request interceptor. */ }
      finally { this.educationSignupBusy = null }
    },
    applyEducationDefaults() {
      this.$set(this.form, 'isSku', 0)
      if (!this.form.educationExt) this.$set(this.form, 'educationExt', this.createDefaultEducationExt())
      if (!this.form.unit) this.$set(this.form, 'unit', '期')
    },
    createDefaultEducationExt() {
      return {
        courseTime: '',
        coursePlace: '',
        teacherName: '',
        lessonCount: null,
        classSizeMax: null,
        classSizeMin: null,
        startDate: null,
        signupStart: null,
        signupEnd: null,
        materialNote: '',
        consultPhone: '13764363947'
      };
    },
    debounce(fn, delay) {
      let timer = null
      return function(...args) {
        clearTimeout(timer)
        timer = setTimeout(() => fn.apply(this, args), delay)
      }
    },
    buildListQueryParams() {
      const params = { ...this.queryParams }
      if (this.searchKeyword && this.searchKeyword.trim()) {
        params.params = { ...(params.params || {}), keyword: this.searchKeyword.trim() }
      }
      return params
    },
    findTreeLabel(nodes, id) {
      if (!nodes || id === null || id === undefined) return ''
      for (const node of nodes) {
        if (node.id === id) return node.label
        if (node.children && node.children.length) {
          const found = this.findTreeLabel(node.children, id)
          if (found) return found
        }
      }
      return ''
    },
    syncTableLayout() {
      this.$nextTick(() => {
        if (this.$refs.goodsTable) {
          this.$refs.goodsTable.doLayout()
        }
      })
    },
    clearFilterTag(key) {
      switch (key) {
        case 'keyword':
          this.searchKeyword = ''
          break
        case 'goodsType':
          this.queryParams.goodsType = null
          break
        case 'status':
          this.queryParams.status = null
          break
        case 'isHot':
          this.queryParams.isHot = null
          break
        case 'deptId':
          this.queryParams.deptId = null
          break
        case 'categoryId':
          this.queryParams.categoryId = null
          break
        case 'goodsName':
          this.queryParams.goodsName = null
          break
        case 'tags':
          this.queryParams.tags = null
          break
        default:
          break
      }
      this.handleQuery()
    },
    // 构建父级SKU选项
    buildParentSkuOptions() {
      const currentId = String(this.currentSku.skuId)
      const hasChildren = this.isTravelSkuEditor && this.skuList.some(sku => String(sku.parSkuId) === currentId)
      this.parentSkuOptions = hasChildren ? [] : this.skuList.filter(sku =>
        (!sku.parSkuId || String(sku.parSkuId) === '0') && String(sku.skuId) !== currentId)
    },
    // 构建SKU树状结构
    buildSkuTree(skuList) {
      const map = {};
      const roots = [];

      // 初始化所有节点
      skuList.forEach(sku => {
        map[sku.skuId] = { ...sku, children: [] };
      });

      // 构建父子关系
      skuList.forEach(sku => {
        const node = map[sku.skuId];
        if (sku.parSkuId === 0) {
          roots.push(node);
        } else {
          const parent = map[sku.parSkuId];
          if (parent) {
            parent.children.push(node);
          } else {
            roots.push(node);
          }
        }
      });

      return roots;
    },
    handleOptionDialogClose(done) {
      // 只有在确实有修改时才更新数据
      const index = this.skuList.findIndex(item => item.skuId === this.currentSku.skuId);
      if (index !== -1) {
        // 确保深拷贝选项数据
        this.$set(this.skuList[index], 'options', [...this.currentSku.options]);
      }
      done();
    },
    // 添加SKU到列表
    addSkuToList() {
      this.$refs['skuForm'].validate(valid => {
        if (valid) {
          if (this.isTravelSkuEditor && this.currentSku.validTime && this.currentSku.invalidTime &&
              this.currentSku.validTime > this.currentSku.invalidTime) {
            this.$modal.msgError('有效期结束不能早于开始')
            return
          }
          if (this.isTravelSkuEditor && !this.currentSku.parSkuId) this.currentSku.parSkuId = 0
          if (this.currentSku.skuId) {
            // 编辑模式 - 更新现有SKU
            const index = this.skuList.findIndex(item => item.skuId === this.currentSku.skuId);
            if (index !== -1) {
              this.$set(this.skuList, index, {...this.currentSku});
            }
          } else {
            // 新增模式 - 添加新SKU
            this.currentSku.skuId = 'temp_' + Date.now(); // 临时ID
            this.skuList.push({...this.currentSku});
          }
          this.skuDialogVisible = false;
        }
      });
    },
    // 添加属性选项到当前SKU
    addOptionToCurrentSku() {
      this.$refs['optionForm'].validate(valid => {
        if (valid) {
          // 确保 currentSku.options 存在且为数组
          if (!this.currentSku.options) {
            this.$set(this.currentSku, 'options', []);
          }

          if (this.currentOption.optionId && this.currentOption.optionId.toString().startsWith('temp_')) {
            // 编辑现有选项
            const index = this.currentSku.options.findIndex(
              item => item.optionId === this.currentOption.optionId
            );
            if (index !== -1) {
              this.$set(this.currentSku.options, index, {...this.currentOption});
            }
          } else if (!this.currentOption.optionId) {
            // 新增选项
            this.currentOption.optionId = 'temp_' + Date.now();
            this.currentSku.options.push({...this.currentOption});
          } else {
            // 编辑已有选项
            const index = this.currentSku.options.findIndex(
              item => item.optionId === this.currentOption.optionId
            );
            if (index !== -1) {
              this.$set(this.currentSku.options, index, {...this.currentOption});
            }
          }
          this.optionEditDialogVisible = false;
        }
      });
    },
    // 获取SKU列表
    getSkuList() {
      /*listSku(this.goodsId).then(response => {
        this.skuList = response.data;
        // 构建父SKU选项
        this.parentSkuOptions = this.skuList.filter(item => item.parSkuId === 0);
      });*/
    },
    // 添加SKU
    handleAddSku() {
      this.skuDialogTitle = '添加规格';
      this.currentSku = {
        skuId: null,
        goodsId: this.goodsId,
        skuName: '',
        skuType: '201',
        skuCode: '',
        parSkuId: 0,
        ...(this.isTravelSkuEditor ? { stock: 999 } : {}),
        sortOrder: 0,
        status: '1',
        validTime: null,
        invalidTime: null,
        options: []
      };
      this.buildParentSkuOptions(); // 添加这行
      this.skuDialogVisible = true;
    },
    // 编辑SKU时加载属性选项
    handleEditSku(row) {
      this.skuDialogTitle = '编辑规格';
      // 从 skuList 中查找完整且最新的SKU数据
      const existingSku = this.skuList.find(item => item.skuId === row.skuId);
      if (existingSku) {
        // 使用 skuList 中的完整数据
        this.currentSku = this.normalizeSkuStatus({ ...existingSku });
      } else {
        // 如果在 skuList 中找不到，则使用传入的 row 数据
        this.currentSku = this.normalizeSkuStatus({
          ...row,
          options: row.options || []
        });
      }
      this.buildParentSkuOptions();
      this.skuDialogVisible = true;
    },
    /** 规格状态统一为字符串 '1'/'0'，避免开关与展示因类型不一致一直显示停用 */
    isSkuStatusEnabled(status) {
      return status === 1 || status === '1' || status === true || status === '启用';
    },
    normalizeSkuStatus(sku) {
      if (!sku) return sku;
      const enabled = this.isSkuStatusEnabled(sku.status);
      return { ...sku, status: enabled ? '1' : '0' };
    },
    moveSku(fromId, toId, after) {
      const reordered = reorderTravelSkus(this.skuList, fromId, toId, after)
      if (reordered === this.skuList) return
      reordered.forEach((sku, index) => this.$set(sku, 'sortOrder', index + 1))
      this.skuList = reordered
    },
    setSkuValidity(key, value) {
      this.$set(this.currentSku, 'params', { ...this.currentSku.params, [key]: !value })
    },
    // 删除SKU
    removeSku(row) {
      if (this.isTravelSkuEditor) {
        if (this.skuList.some(sku => String(sku.parSkuId) === String(row.skuId))) {
          this.$modal.msgError('请先处理该规格下的子规格')
          return
        }
        const hint = this.copyMode ? '' : '保存时，需要保留给历史订单的规格会停用。'
        this.$modal.confirm('确认移除规格「' + row.skuName + '」？' + hint).then(() => {
          const index = this.skuList.findIndex(sku => sku.skuId === row.skuId)
          if (index < 0) return
          this.skuList.splice(index, 1)
          if (!String(row.skuId).startsWith('temp_')) this.removedSkuIds.push(row.skuId)
        }).catch(() => {})
        return
      }
      this.$modal.confirm('确认要删除规格 "' + row.skuName + '" 吗？').then(() => {
        const index = this.skuList.findIndex(item => item.skuId === row.skuId);
        if (index !== -1) {
          this.skuList.splice(index, 1);
        }
        this.$modal.msgSuccess("删除成功");
      }).catch(() => {});
    },
    // 删除SKU
    handleDeleteSku(row) {
      this.$modal.confirm('确认要删除规格 "' + row.skuName + '" 吗？').then(() => {
        //return delSku(row.skuId);
      }).then(() => {
        this.getSkuList();
        this.$modal.msgSuccess("删除成功");
      }).catch(() => {});
    },
    // 处理特色选择
    handleFeatureSelect(value) {
      // 如果选择的是预定义特色，自动填充名称和标识符
      //const selectedOption = this.featureOptions.find(option => option.value === value);
      this.featureFormData.selectedFeature = value;
    },
    // 提交SKU表单
    submitSkuForm() {
      this.$refs['skuForm'].validate(valid => {
        if (valid) {
          if (this.currentSku.skuId) {
            /*updateSku(this.currentSku).then(response => {
              this.$modal.msgSuccess("修改成功");
              this.skuDialogVisible = false;
              this.getSkuList();
            });*/
          } else {
            /*addSku(this.currentSku).then(response => {
              this.$modal.msgSuccess("新增成功");
              this.skuDialogVisible = false;
              this.getSkuList();
            });*/
          }
        }
      });
    },
    // 管理SKU属性选项
    handleManageOptions(row) {
      // 从 skuList 中查找完整且最新的SKU数据
      const existingSku = this.skuList.find(item => item.skuId === row.skuId);
      if (existingSku) {
        // 使用 skuList 中的完整数据
        this.currentSku = { ...existingSku };
      } else {
        // 如果在 skuList 中找不到，则使用传入的 row 数据
        this.currentSku = {
          ...row,
          options: row.options || []
        };
      }
      this.optionDialogVisible = true;
    },
    // 获取SKU属性选项
    getSkuOptions(skuId) {
      /*listSkuOption(skuId).then(response => {
        this.skuOptions = response.data;
      });*/
    },
    // 添加属性选项
    handleAddOption() {
      this.optionDialogTitle = '添加属性选项';
      this.currentOption = {
        optionId: null,
        goodsId: this.goodsId,
        skuId: this.currentSku.skuId,
        optionType: '',
        optionName: '',
        optionValue: '',
        optionValueUnit: '',
        optionSort: 1,
        status: '1',
        skuSeqNo: 1
      };
      this.optionEditDialogVisible = true;
    },
    // 编辑属性选项
    handleEditOption(row) {
      this.optionDialogTitle = '编辑属性选项';
      this.currentOption = { ...row };
      this.optionEditDialogVisible = true;
    },
    // 删除属性选项
    removeOption(row) {
      this.$modal.confirm('确认要删除属性选项 "' + row.optionName + '" 吗？').then(() => {
        const index = this.currentSku.options.findIndex(item => item.optionId === row.optionId);
        if (index !== -1) {
          this.currentSku.options.splice(index, 1);
        }
        this.$modal.msgSuccess("删除成功");
      }).catch(() => {});
    },
    // 删除属性选项
    handleDeleteOption(row) {
      this.$modal.confirm('确认要删除属性选项 "' + row.optionName + '" 吗？').then(() => {
        //return delSkuOption(row.optionId);
      }).then(() => {
        //this.getSkuOptions(this.currentSku.skuId);
        this.$modal.msgSuccess("删除成功");
      }).catch(() => {});
    },
    // 提交属性选项表单
    submitOptionForm() {
      this.$refs['optionForm'].validate(valid => {
        if (valid) {
          if (this.currentOption.optionId) {
            /*updateSkuOption(this.currentOption).then(response => {
              this.$modal.msgSuccess("修改成功");
              this.optionEditDialogVisible = false;
              this.getSkuOptions(this.currentSku.skuId);
            });*/
          } else {
            /*addSkuOption(this.currentOption).then(response => {
              this.$modal.msgSuccess("新增成功");
              this.optionEditDialogVisible = false;
              this.getSkuOptions(this.currentSku.skuId);
            });*/
          }
        }
      });
    },
    // 添加特色标签页
    addFeatureTab() {
      if (!this.$refs.featureForm) {
        this.$message.error('表单引用不存在');
        return;
      }

      this.$refs.featureForm.validate((valid) => {
        if (valid) {
          // 使用 featureFormData.selectedFeature 替代 selectedFeature
          const key = this.featureFormData.selectedFeature;
          const selectedOption = this.featureOptions.find(option => option.value === key);
          const name = selectedOption ? selectedOption.label : key;

          // 检查是否已存在
          const exists = this.featureTabs.some(tab => tab.key === key);
          if (exists) {
            this.$message.warning('该特色已存在');
            return;
          }

          // 添加新标签页
          this.featureTabs.push({
            key: key,
            label: name,
            custom: true
          });

          // 设置为当前激活标签
          this.activeFeatureTab = key;

          // 初始化内容（动态添加到 form.features）
          if (!this.form.features) {
            this.$set(this.form, 'features', {});
          }
          if (!this.form.features[key]) {
            this.$set(this.form.features, key, '');
          }

          // 关闭对话框并重置表单
          this.showAddFeatureDialog = false;
          this.featureFormData.selectedFeature = '';
        } else {
          this.$message.warning('请选择商品特色');
        }
      });
    },

// 删除特色标签页
    removeFeatureTab(key) {
      this.$confirm(`确定要删除"${this.getFeatureLabel(key)}"特色吗？`, '提示', {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        type: 'warning'
      }).then(() => {
        // 找到要删除的标签索引
        const index = this.featureTabs.findIndex(tab => tab.key === key);
        if (index !== -1) {
          // 删除标签配置
          this.featureTabs.splice(index, 1);
          // 删除对应数据
          this.$delete(this.form.features, key);

          // 如果删除的是当前激活的tab，切换到第一个tab或清空
          if (this.featureTabs.length > 0 && this.activeFeatureTab === key) {
            this.activeFeatureTab = this.featureTabs[0].key;
          } else if (this.featureTabs.length === 0) {
            this.activeFeatureTab = '';
          }
        }

        this.$message.success('删除成功');
      }).catch(() => {});
    },

// 获取特色标签的显示名称
    getFeatureLabel(key) {
      const feature = this.featureTabs.find(tab => tab.key === key);
      return feature ? feature.label : key;
    },
    /** 查询商品列表 */
    getList() {
      this.loading = true;
      return listApp_goods(this.buildListQueryParams()).then(response => {
        this.app_goodsList = response.rows;
        this.total = response.total;
        this.syncTableLayout();
      }).finally(() => { this.loading = false });
    },
    /** 转换分站数据结构 */
    normalizerDept(node) {
      if (node.children && !node.children.length) {
        delete node.children;
      }
      return {
        id: node.deptId,
        label: node.deptName,
        children: node.children
      };
    },
    /** 转换商品分类数据结构 */
    normalizerCategory(node) {
      if (node.children && !node.children.length) {
        delete node.children;
      }
      return {
        id: node.categoryId,
        label: node.categoryName,
        children: node.children
      };
    },
    /** 查询部门列表 */
    getDeptList() {
      // this.loading = true;
      listDept(this.queryParams).then(response => {
        this.deptList = this.handleTree(response.data, "deptId");
        // this.loading = false;
      });
    },
    /** 查询部门下拉树结构 */
    getDeptTreeselect() {
      listDept().then(response => {
        this.deptOptions = [];
        const data = { deptId: 0, deptName: '无站点', children: [] };
        data.children = this.handleTree(response.data, "deptId", "parentId");
        this.deptOptions.push(data);
      });
    },
    /** 查询商品分类下拉树结构 */
    getCategoryTreeselect() {
      listApp_goods_category().then(response => {
        this.app_goods_categoryOptions = [];
        const data = { categoryId: 0, categoryName: '无分类', children: [] };
        data.children = this.handleTree(response.data, "categoryId", "parentId");
        this.app_goods_categoryOptions.push(data);
      });
    },
    editorSnapshot() {
      // Quill represents a cleared field as an empty paragraph.
      const contentValue = html => html === '<p><br></p>' ? null : html
      const features = {}
      for (const key of Object.keys(this.form.features || {})) {
        features[key] = contentValue(this.form.features[key])
      }
      const form = { ...this.form, features, content: contentValue(this.form.content) }
      return JSON.stringify([form, this.skuList, this.featureTabs, this.removedSkuIds],
        (key, value) => value == null || value === '' ? null : value)
    },
    openListingEditor(title) {
      this.title = title
      this.editorBaseline = null
      this.open = true
      // Capture after Vue applies type defaults and the form controls initialize.
      this.$nextTick(() => {
        if (this.open) this.editorBaseline = this.editorSnapshot()
      })
    },
    requestEditorClose() {
      if (!this.open || this.saving || this.previewVisible || this.closePromptVisible) return
      if (this.editorBaseline === this.editorSnapshot()) {
        this.open = false
        return
      }
      this.closePromptVisible = true
    },
    discardEditorChanges() {
      if (!this.closePromptVisible) return
      this.closePromptVisible = false
      this.open = false
    },
    previewEditorChanges() {
      if (!this.closePromptVisible) return
      this.closePromptVisible = false
      this.preparePreview()
    },
    cancelFeature(){
      this.showAddFeatureDialog = false;
      this.featureFormData.selectedFeature = ''; // 重置表单数据
    },
    // 表单重置
    reset() {
      this.copyMode = false;
      this.vipPriceCustomized = false;
      this.initialPublicationStatus = '0';
      this.form = {
        goodsId: null,
        categoryId: null,
        categoryIds: null,
        deptId: null,
        goodsName: null,
        goodsCover: null,
        goodsImages: null,
        description: null,
        tags: null,
        price: null,
        vipPrice: null,
        unit: null,
        specifications: null,
        stock: null,
        goodsType: null,
        isTop: null,
        isHot: null,
        attrIds: null,
        attrValues: null,
        isSku: 0,
        awardType: null,
        awardParentRatio: null,
        awardGrandParentRatio: null,
        content: null,
        expressFee: null,
        weight: null,
        viewCount: null,
        saleCount: null,
        createTime: null,
        updateTime: null,
        status: '0',
        features: {},  // 保持空对象，用于动态添加
        educationExt: null
      };
      this.featureTabs = []; // 清空特色标签
      this.activeFeatureTab = ''; // 重置激活的标签页
      this.skuList = [];
      this.removedSkuIds = [];
      this.currentSku = {
        skuId: null,
        goodsId: null,
        skuName: '',
        skuType: '201',
        skuCode: '',
        parSkuId: 0,
        sortOrder: 0,
        status: '1',
        validTime: null,
        invalidTime: null,
        options: []
      };
      this.skuOptions = [];
      this.resetForm("form");
    },
    /** 搜索按钮操作 */
    handleQuery() {
      this.queryParams.pageNum = 1;
      this.getList();
    },
    /** 排序触发事件 */
    handleSortChange(column) {
      if (!column.prop || !column.order) {
        this.queryParams.orderByColumn = 'goodsId';
        this.queryParams.isAsc = 'descending';
        this.defaultSort = { prop: 'goodsId', order: 'descending' };
      } else {
        this.queryParams.orderByColumn = column.prop;
        this.queryParams.isAsc = column.order;
        this.defaultSort = { prop: column.prop, order: column.order };
      }
      this.handleQuery();
    },
    /** 重置按钮操作 */
    resetQuery() {
      this.searchKeyword = '';
      this.showAdvancedSearch = false;
      this.queryParams.orderByColumn = 'goodsId';
      this.queryParams.isAsc = 'descending';
      this.defaultSort = { prop: 'goodsId', order: 'descending' };
      this.resetForm("queryForm");
      this.handleQuery();
    },
    // 多选框选中数据
    handleSelectionChange(selection) {
      this.ids = selection.map(item => item.goodsId)
      this.single = selection.length !== 1
      this.multiple = !selection.length
    },
    /** 新增按钮操作 */
    handleAdd() {
      if (this.open || this.previewVisible || this.editorLoading) return
      this.editSection = 'basic';
      this.reset();
      this.getCategoryTreeselect();
      this.getDeptTreeselect();
      this.openListingEditor("添加商品");
    },
    handleUpdate(row) {
      return this.loadListingEditor(row.goodsId || this.ids[0], false)
    },
    handleCopy(row) {
      if (this.canCopy) return this.loadListingEditor(row.goodsId, true)
    },
    async loadListingEditor(goodsId, copy) {
      if (!goodsId || this.open || this.previewVisible || this.editorLoading) return
      this.editorLoading = true
      try {
        const { data } = await getApp_goods(goodsId)
        if (this._isDestroyed) return
        if (!data) {
          this.$modal.msgError('商品不存在或已删除')
          return
        }
        let detail = data
        if (copy) {
          try {
            detail = createListingCopy('goods', data)
          } catch (error) {
            this.$modal.msgError(error.message)
            return
          }
        }
        this.reset()
        this.copyMode = copy
        this.editSection = 'basic'
        this.getCategoryTreeselect()
        this.getDeptTreeselect()
        this.form = detail
        this.initialPublicationStatus = String(detail.status)
        if (this.isEducationGoods) this.applyEducationDefaults()
        if (this.isSingleSku) {
          this.handleVipPriceInput(defaultVipPrice(this.form.price, this.form.vipPrice))
        }
        this.skuList = (detail.optionList || []).map(sku => this.normalizeSkuStatus(sku))
        if (Array.isArray(detail.features)) {
          const featureList = detail.features
          this.form.features = {}
          featureList.forEach(item => {
            const key = item.sectionId
            this.featureTabs.push({ key, label: item.sectionName, custom: true, minContentLength: item.minContentLength })
            this.$set(this.form.features, key, item.content || '')
          })
        } else {
          this.form.features = detail.features || {}
          this.featureTabs = Object.keys(this.form.features).map(key => ({ key, label: this.formatLabel(key), custom: true }))
        }
        if (this.featureTabs.length) this.activeFeatureTab = this.featureTabs[0].key
        this.openListingEditor(copy ? '复制商品' : '修改商品')
      } finally {
        this.editorLoading = false
      }
    },
    // 格式化标签显示名称
    formatLabel(key) {
      const map = this.isEducationGoods ? educationFeatureLabelMap : hotelFeatureLabelMap;
      return map[key] || key.charAt(0).toUpperCase() + key.slice(1);
    },
    /** 属性配置 */
    handleSku(row) {
      // this.reset();
      // const goodsId = row.goodsId
      // this.$router.push({path: "/goods/app_goods_sku_data", query: {goodsId: goodsId}});
      this.reset();
      const goodsId = row.goodsId
      this.$router.push({ path: "/goods/app_goods_sku_data", query: { goodsId: goodsId } });
    },
    /** 提交按钮 */
    commitForm() {
      if (this.saving) return;
      if (!this.preparePricing()) return
      this.$refs["form"].validate(valid => {
        if (valid && !this.saving) {
          const travelSkus = this.isTravelSkuEditor && this.form.isSku === 1
          const skuDraft = travelSkus ? travelSkuRows(this.skuList).map(row => row.sku) : this.skuList
          const skuError = travelSkus && travelSkuValidation(skuDraft, this.form.optionList)
          if (skuError) {
            this.previewVisible = false
            this.editSection = 'pricing'
            this.$modal.msgError(skuError)
            return
          }
          // 整合所有数据（商品信息、SKU列表、商品特色）
          // 轁换 features 数据结构
          const featureList = [];
          if (this.form.features && typeof this.form.features === 'object') {
            Object.keys(this.form.features).forEach((key, index) => {
              const featureTab = this.featureTabs.find(tab => tab.key === key);
              if (featureTab) {
                featureList.push({
                  sectionId: key,
                  sectionName: featureTab.label,
                  content: this.form.features[key],
                  sortOrder: index,
                  minContentLength: featureTab.minContentLength ?? 250
                });
              }
            });
          }
          // 处理SKU列表，将临时ID替换为null
          const processedSkuList = skuDraft.map((sku, index) => {
            // 确保options字段存在且为数组

            // 处理临时ID
            let thetmpSkuId = ''+sku.skuId;
            let thetmpParSkuId = ''+sku.parSkuId;
            let processedSkuId = sku.skuId;
            let processedParSkuId = sku.parSkuId;
            if (processedSkuId && processedSkuId.toString().startsWith('temp_')) {
              processedSkuId = null;
            }
            if (processedParSkuId && processedParSkuId.toString().startsWith('temp_')) {
              processedParSkuId = null;
            }

            let processedOptions = [];
            if (Array.isArray(sku.options)) {
              processedOptions = sku.options.map(option => {
                // 如果optionId以'temp_'开头，则置为空
                if (option.optionId && option.optionId.toString().startsWith('temp_')) {
                  return {
                    ...option,
                    skuId: processedSkuId,
                    optionId: null // 将临时optionId置为空
                  };
                }
                return option;
              });
            }

            return {
              ...sku,
              ...(travelSkus ? { sortOrder: index + 1 } : {}),
              skuId: processedSkuId,
              parSkuId: travelSkus && !thetmpParSkuId.startsWith('temp_') ? (processedParSkuId || 0) : processedParSkuId,
              tmpSkuId: thetmpSkuId,
              tmpParSkuId: thetmpParSkuId,
              options: processedOptions
            };
          });
          const formData = {
            ...this.form,
            optionList: this.isEducationGoods ? [] : processedSkuList,
            features: featureList
          };
          if (travelSkus && this.removedSkuIds.length) formData.removedSkuIds = [...this.removedSkuIds]
          if (this.isEducationGoods) {
            const ext = formData.educationExt || this.createDefaultEducationExt()
            formData.educationExt = { ...ext, signupEnd: ext.signupEnd || '' }
          }
          const updating = !this.copyMode && this.form.goodsId != null
          this.saving = true
          const request = this.copyMode ? submitListingCopy('goods', formData, addApp_goods)
            : updating ? updateApp_goods(formData) : addApp_goods(formData)
          request.then(() => {
            this.$modal.msgSuccess(updating ? '修改成功' : '新增成功')
            this.previewVisible = false
            this.open = false
            this.getList()
          }).finally(() => { this.saving = false })
        }
      });
    },
    /** 删除按钮操作 */
    handleDelete(row) {
      const goodsIds = row.goodsId || this.ids;
      this.$modal.confirm('是否确认删除商品编号为"' + goodsIds + '"的数据项？').then(function () {
        return delApp_goods(goodsIds);
      }).then(() => {
        this.getList();
        this.$modal.msgSuccess("删除成功");
      }).catch(() => { });
    },
    /** 导出按钮操作 */
    handleExport() {
      this.download('system/app_goods/export', {
        ...exportQuery(this.buildListQueryParams())
      }, `app_goods_${new Date().getTime()}.xlsx`)
    }
  }
};
</script>
<style scoped>
.sku-card-header { display: flex; justify-content: space-between; align-items: center; gap: 8px; white-space: nowrap; }
.listing-mobile-signup { display: flex; align-items: center; gap: 8px; margin: 6px 0; font-size: 13px; }
.listing-mobile-actions { flex-wrap: wrap; }
.filter-card {
  background: #fff;
  border-radius: 8px;
  padding: 16px 16px 4px;
  margin-bottom: 12px;
  border: 1px solid #ebeef5;
}

.goods-search-form {
  .search-primary,
  .search-advanced {
    display: flex;
    flex-wrap: wrap;
    align-items: flex-start;
  }

  .search-advanced {
    padding-top: 4px;
    border-top: 1px dashed #ebeef5;
    margin-top: 4px;
  }

  .keyword-item {
    ::v-deep .el-input-group__append {
      padding: 0 12px;
      background: #409eff;
      border-color: #409eff;
      color: #fff;
    }
  }

  .active-filters {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px;
    padding: 8px 0 4px;
    border-top: 1px solid #f0f2f5;
    margin-top: 8px;

    .filter-label {
      font-size: 12px;
      color: #909399;
    }
  }
}

.goods-page {
  ::v-deep .el-table {
    .cell {
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
      line-height: 23px;
    }

    .cell > div {
      display: inline-block;
      max-width: 100%;
      vertical-align: middle;
      line-height: 23px;
    }

    .el-tag {
      vertical-align: middle;
    }
  }
}

.add-feature-tab {
  position: absolute;
  right: 100px;
  top: 15px;
}

.feature-header {
  text-align: right;
  margin-bottom: 10px;
}
.tip-text {
  font-size: 12px;
  color: #999;
  margin-top: 5px;
}
</style>
<style>
.travel-sku-dialog { max-width: calc(100vw - 24px); }
.travel-sku-dialog .el-date-editor.el-input, .travel-sku-dialog .el-select { max-width: 100%; }
@media (max-width: 600px) {
  .travel-sku-dialog .el-dialog__body { padding: 12px; }
  .travel-sku-dialog .el-radio { margin-right: 12px; }
}
</style>
