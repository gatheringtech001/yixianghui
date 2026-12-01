<template>
  <div class="app-container goods-orders-page">
    <el-tabs v-model="orderScope" @tab-click="handleOrderScopeChange">
      <el-tab-pane label="全部订单" name="all" />
      <el-tab-pane v-for="entry in serviceEntries" :key="entry.scope" :label="entry.label" :name="entry.scope" />
    </el-tabs>

    <el-form :model="queryParams" ref="queryForm" size="small" :inline="true" v-show="showSearch" label-width="110px">
      <el-form-item label="用户ID" prop="userId" v-if="false">
        <el-input
          v-model="queryParams.userId"
          placeholder="请输入用户ID"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item label="商品ID" prop="goodsId" v-if="false">
        <el-input
          v-model="queryParams.goodsId"
          placeholder="请输入商品ID"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item v-if="orderScope !== 'hotel'" label="所属分站" prop="deptId">
        <el-input
          v-model="queryParams.deptId"
          placeholder="请输入所属分站"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item v-if="orderScope === 'education'" label="科目" prop="categoryId">
        <el-select v-model="queryParams.categoryId" placeholder="全部科目" class="order-category-select"
                   clearable @change="handleQuery">
          <el-option v-for="subject in educationSubjects" :key="subject.categoryId"
                     :label="subject.categoryName" :value="subject.categoryId" />
        </el-select>
      </el-form-item>
      <el-form-item v-else-if="orderScope !== 'activity'" label="商品分类" prop="categoryId">
        <treeselect v-model="queryParams.categoryId" :options="scopedCategoryOptions" :normalizer="normalizeCategory"
                    placeholder="全部分类" class="order-category-select" @input="handleQuery" />
      </el-form-item>
      <el-form-item label="关键词" prop="goodsName">
        <el-input v-model="queryParams.goodsName" :placeholder="orderScope === 'activity' ? '输入活动名称' : orderScope === 'all' ? '输入商品或活动名称' : '输入商品名称'" clearable
                  @clear="handleQuery" @keyup.enter.native="handleQuery" />
      </el-form-item>
      <el-form-item label="订单号" prop="orderNo">
        <el-input
          v-model="queryParams.orderNo"
          placeholder="请输入订单号"
          clearable
          @keyup.enter.native="handleQuery"
        />
      </el-form-item>
      <el-form-item v-if="orderScope === 'all' || orderScope === 'activity'" label="筛选日期" prop="createdRange">
        <el-date-picker v-model="queryParams.createdRange" type="daterange" value-format="yyyy-MM-dd"
                        class="order-date-select" unlink-panels range-separator="至"
                        start-placeholder="下单开始日期" end-placeholder="下单结束日期" @change="handleQuery" />
      </el-form-item>
      <el-form-item v-if="orderScope === 'hotel'" label="来源" prop="orderOrigin">
        <el-select v-model="queryParams.orderOrigin" placeholder="请选择来源" clearable>
          <el-option label="小程序" value="mini_program" />
          <el-option label="飞书历史" value="feishu_history" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="orderScope === 'hotel'" label="飞书订单编号" prop="feishuOrderNo">
        <el-input v-model="queryParams.feishuOrderNo" placeholder="请输入飞书订单编号" clearable @keyup.enter.native="handleQuery" />
      </el-form-item>
      <el-form-item v-if="orderScope === 'hotel'" label="渠道" prop="channel">
        <el-input v-model="queryParams.channel" placeholder="请输入渠道" clearable @keyup.enter.native="handleQuery" />
      </el-form-item>
      <el-form-item v-if="orderScope === 'hotel'" label="旅居基地" prop="travelBaseName">
        <el-input v-model="queryParams.travelBaseName" placeholder="请输入旅居基地" clearable @keyup.enter.native="handleQuery" />
      </el-form-item>
<!--      <el-form-item label="商品合计金额" prop="moneyTotal">-->
<!--        <el-input-->
<!--          v-model="queryParams.moneyTotal"-->
<!--          placeholder="请输入商品合计金额"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="折扣金额" prop="moneyDiscount">-->
<!--        <el-input-->
<!--          v-model="queryParams.moneyDiscount"-->
<!--          placeholder="请输入折扣金额"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="商品应付金额" prop="moneyPayable">-->
<!--        <el-input-->
<!--          v-model="queryParams.moneyPayable"-->
<!--          placeholder="请输入商品应付金额"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="快递费" prop="moneyExpress">-->
<!--        <el-input-->
<!--          v-model="queryParams.moneyExpress"-->
<!--          placeholder="请输入快递费"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
      <el-form-item label="支付状态" prop="payStatus">
        <el-select v-model="queryParams.payStatus" placeholder="请选择支付状态" clearable>
          <el-option
            v-for="dict in dict.type.order_pay_status"
            :key="dict.value"
            :label="dict.label"
            :value="dict.value"
          />
        </el-select>
      </el-form-item>
<!--      <el-form-item label="支付金额" prop="payMoney">-->
<!--        <el-input-->
<!--          v-model="queryParams.payMoney"-->
<!--          placeholder="请输入支付金额"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="支付方式" prop="payType">-->
<!--        <el-select v-model="queryParams.payType" placeholder="请选择支付方式" clearable>-->
<!--          <el-option-->
<!--            v-for="dict in dict.type.pay_type"-->
<!--            :key="dict.value"-->
<!--            :label="dict.label"-->
<!--            :value="dict.value"-->
<!--          />-->
<!--        </el-select>-->
<!--      </el-form-item>-->
<!--      <el-form-item label="支付时间" prop="payTime">-->
<!--        <el-date-picker clearable-->
<!--          v-model="queryParams.payTime"-->
<!--          type="date"-->
<!--          value-format="yyyy-MM-dd"-->
<!--          placeholder="请选择支付时间">-->
<!--        </el-date-picker>-->
<!--      </el-form-item>-->
<!--      <el-form-item label="商品总数量" prop="goodsCount">-->
<!--        <el-input-->
<!--          v-model="queryParams.goodsCount"-->
<!--          placeholder="请输入商品总数量"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="使用优惠券的id集合，逗号分割" prop="couponGotIds">-->
<!--        <el-input-->
<!--          v-model="queryParams.couponGotIds"-->
<!--          placeholder="请输入使用优惠券的id集合，逗号分割"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="发货时间" prop="sendTime">-->
<!--        <el-date-picker clearable-->
<!--          v-model="queryParams.sendTime"-->
<!--          type="date"-->
<!--          value-format="yyyy-MM-dd"-->
<!--          placeholder="请选择发货时间">-->
<!--        </el-date-picker>-->
<!--      </el-form-item>-->
<!--      <el-form-item label="发货快递名称" prop="sendExpressName">-->
<!--        <el-input-->
<!--          v-model="queryParams.sendExpressName"-->
<!--          placeholder="请输入发货快递名称"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="发货快递标识" prop="sendExpressSimple">-->
<!--        <el-input-->
<!--          v-model="queryParams.sendExpressSimple"-->
<!--          placeholder="请输入发货快递标识"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="发货快递单号" prop="sendExpressNo">-->
<!--        <el-input-->
<!--          v-model="queryParams.sendExpressNo"-->
<!--          placeholder="请输入发货快递单号"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="核销码" prop="checkNum">-->
<!--        <el-input-->
<!--          v-model="queryParams.checkNum"-->
<!--          placeholder="请输入核销码"-->
<!--          clearable-->
<!--          @keyup.enter.native="handleQuery"-->
<!--        />-->
<!--      </el-form-item>-->
<!--      <el-form-item label="是否已核销" prop="isChecked">-->
<!--        <el-select v-model="queryParams.isChecked" placeholder="请选择是否已核销" clearable>-->
<!--          <el-option-->
<!--            v-for="dict in dict.type.common_is_not"-->
<!--            :key="dict.value"-->
<!--            :label="dict.label"-->
<!--            :value="dict.value"-->
<!--          />-->
<!--        </el-select>-->
<!--      </el-form-item>-->
<!--      <el-form-item label="收货时间" prop="receiveTime">-->
<!--        <el-date-picker clearable-->
<!--          v-model="queryParams.receiveTime"-->
<!--          type="date"-->
<!--          value-format="yyyy-MM-dd"-->
<!--          placeholder="请选择收货时间">-->
<!--        </el-date-picker>-->
<!--      </el-form-item>-->
<!--      <el-form-item label="是否已经发放奖励" prop="isAward">-->
<!--        <el-select v-model="queryParams.isAward" placeholder="请选择是否已经发放奖励" clearable>-->
<!--          <el-option-->
<!--            v-for="dict in dict.type.common_is_not"-->
<!--            :key="dict.value"-->
<!--            :label="dict.label"-->
<!--            :value="dict.value"-->
<!--          />-->
<!--        </el-select>-->
<!--      </el-form-item>-->
      <el-form-item v-if="orderScope !== 'hotel' && orderScope !== 'activity'" label="是否已评论" prop="isComment">
        <el-select v-model="queryParams.isComment" placeholder="请选择是否已评论" clearable>
          <el-option
            v-for="dict in dict.type.common_is_not"
            :key="dict.value"
            :label="dict.label"
            :value="dict.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="orderScope !== 'hotel' && orderScope !== 'activity'" label="是否申请取消" prop="isApplyCancel">
        <el-select v-model="queryParams.isApplyCancel" placeholder="请选择是否申请取消" clearable>
          <el-option
            v-for="dict in dict.type.common_is_not"
            :key="dict.value"
            :label="dict.label"
            :value="dict.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="orderScope !== 'hotel' && orderScope !== 'activity'" label="商户是否已结算" prop="isCash">
        <el-select v-model="queryParams.isCash" placeholder="请选择商户是否已结算" clearable>
          <el-option
            v-for="dict in dict.type.common_is_not"
            :key="dict.value"
            :label="dict.label"
            :value="dict.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="orderScope !== 'hotel'" label="订单状态" prop="status">
        <el-select v-model="queryParams.status" placeholder="请选择订单状态" clearable>
          <el-option
            v-for="dict in dict.type.order_status"
            :key="dict.value"
            :label="dict.label"
            :value="dict.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="orderScope === 'hotel'" label="旅居状态" prop="travelStatus">
        <el-select v-model="queryParams.travelStatus" placeholder="请选择旅居状态" clearable>
          <el-option
            v-for="item in travelStatusOptions"
            :key="item.value"
            :label="item.label"
            :value="item.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="el-icon-search" size="mini" @click="handleQuery">搜索</el-button>
        <el-button icon="el-icon-refresh" size="mini" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col v-if="canExport" :span="1.5"><el-button type="warning" plain icon="el-icon-download" size="mini" @click="handleRosterExport">{{ goodsOnlyExport ? '导出商品名单' : '导出名单' }}</el-button></el-col>
      <el-col v-if="orderScope !== 'activity'" :span="1.5">
        <el-button
          type="primary"
          plain
          icon="el-icon-plus"
          size="mini"
          @click="handleAdd"
          v-hasPermi="['system:app_goods_order:add']"
        >新增</el-button>
      </el-col>
      <el-col v-if="orderScope !== 'activity'" :span="1.5">
        <el-button
          type="success"
          plain
          icon="el-icon-edit"
          size="mini"
          :disabled="single"
          @click="handleUpdate"
          v-hasPermi="['system:app_goods_order:edit']"
        >修改</el-button>
      </el-col>
      <el-col v-if="orderScope !== 'activity'" :span="1.5">
        <el-button
          type="danger"
          plain
          icon="el-icon-delete"
          size="mini"
          :disabled="multiple"
          @click="handleDelete"
          v-hasPermi="['system:app_goods_order:remove']"
        >删除</el-button>
      </el-col>
      <el-col v-if="canExport" :span="1.5">
        <el-button type="warning" plain icon="el-icon-download" size="mini"
                   @click="handleExport">{{ goodsOnlyExport ? '导出商品订单' : '导出' }}</el-button>
      </el-col>
      <right-toolbar :showSearch.sync="showSearch" @queryTable="getList"></right-toolbar>
    </el-row>

    <el-table
      :key="orderScope"
      v-loading="loading"
      v-el-table-column-resize
      :data="app_goods_orderList"
      :row-key="orderRowKey"
      :fit="true"
      style="width: 100%;min-width: 400px"
      @selection-change="handleSelectionChange"
    >
      <el-table-column v-if="orderScope !== 'activity'" type="selection" :selectable="canSelectGoodsOrder" width="55" align="center" fixed="left" />
      <el-table-column v-if="orderScope !== 'hotel'" label="所属分站" align="center" prop="deptName" fixed="left" min-width="120" show-overflow-tooltip />
      <el-table-column :label="orderScope === 'hotel' ? '订单编号' : '订单号'" align="center" fixed="left" min-width="180" show-overflow-tooltip>
        <template slot-scope="scope">{{ scope.row.feishuOrderNo || scope.row.orderNo }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel'" label="小程序订单号" align="center" min-width="180" show-overflow-tooltip>
        <template slot-scope="scope">{{ scope.row.orderOrigin === 'mini_program' ? scope.row.orderNo : '—' }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel' || orderScope === 'all'" label="来源" align="center" prop="orderOrigin" min-width="90">
        <template slot-scope="scope">
          <el-tag size="small" :type="scope.row.orderOrigin === 'feishu_history' ? 'warning' : 'success'">
            {{ isActivityOrder(scope.row) ? '活动报名' : scope.row.orderOrigin === 'feishu_history' ? '飞书历史' : '小程序' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="orderScope === 'hotel' ? '旅居基地' : orderScope === 'activity' ? '活动' : orderScope === 'all' ? '商品 / 活动' : '商品'" align="center" min-width="170" show-overflow-tooltip>
        <template slot-scope="scope">
          <span>{{ scope.row.travelBaseName || scope.row.goodsName || '—' }}</span>
          <el-tag v-if="scope.row.orderOrigin === 'feishu_history' && !scope.row.goodsId" size="mini" type="danger">未匹配商品</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="业务分类" align="center" min-width="110">
        <template slot-scope="{row}">{{ businessLabel(row) }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope !== 'activity'" label="商品分类" align="center" prop="categoryName" min-width="120" show-overflow-tooltip>
        <template slot-scope="{row}">{{ categoryLabel(row) }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel'" label="客户" align="center" min-width="130">
        <template slot-scope="scope">
          <div>{{ scope.row.contactName || '—' }}</div>
          <small>{{ maskPhone(scope.row.contactPhone) }}</small>
        </template>
      </el-table-column>
      <el-table-column label="小程序昵称" align="center" prop="miniProgramNickname" min-width="130" show-overflow-tooltip>
        <template slot-scope="scope">{{ scope.row.miniProgramNickname || '未记录' }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel'" label="入住 / 离店" align="center" min-width="190">
        <template slot-scope="scope">
          {{ parseTime(scope.row.checkInDate, '{y}-{m}-{d}') || '—' }} /
          {{ parseTime(scope.row.checkOutDate, '{y}-{m}-{d}') || '—' }}
        </template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel'" label="房型/套餐" align="center" prop="roomType" min-width="140" show-overflow-tooltip />
      <el-table-column v-if="orderScope === 'hotel'" label="房间数" align="center" prop="roomCount" min-width="75" />
      <el-table-column v-if="orderScope === 'hotel'" label="同行人数" align="center" prop="travelerCount" min-width="85" />
      <el-table-column v-if="orderScope === 'hotel'" label="入住晚数" align="center" min-width="85">
        <template slot-scope="scope">{{ displayCount(stayNights(scope.row)) }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel'" label="间夜数" align="center" min-width="75">
        <template slot-scope="scope">{{ displayCount(roomNights(scope.row)) }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope !== 'hotel'" :label="orderScope === 'activity' ? '报名人数' : '数量'" align="center" prop="goodsCount" min-width="70" />
      <el-table-column :label="orderScope === 'hotel' ? '消费金额' : '应付金额'" align="center" prop="moneyPayable" min-width="90" />
      <el-table-column label="支付状态" align="center" prop="payStatus" min-width="90">
        <template slot-scope="scope">
          <span v-if="scope.row.payStatus == null">未记录</span>
          <dict-tag v-else :options="dict.type.order_pay_status" :value="scope.row.payStatus" />
        </template>
      </el-table-column>
      <el-table-column v-if="orderScope !== 'hotel'" label="支付时间" align="center" prop="payTime" min-width="105">
        <template slot-scope="scope">{{ parseTime(scope.row.payTime, '{y}-{m}-{d}') || '—' }}</template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel'" label="旅居状态" align="center" prop="travelStatus" min-width="110">
        <template slot-scope="scope">
          <span v-if="scope.row.travelStatus == null">—</span>
          <el-dropdown
            v-else-if="nextTravelStatuses(scope.row.travelStatus).length"
            @command="status => handleTravelStatusChange(scope.row, status)"
          >
            <el-tag size="small" type="success">
              {{ travelStatusLabel(scope.row.travelStatus) }}
              <i class="el-icon-arrow-down el-icon--right"></i>
            </el-tag>
            <el-dropdown-menu slot="dropdown">
              <el-dropdown-item
                v-for="item in nextTravelStatuses(scope.row.travelStatus)"
                :key="item.value"
                :command="item.value"
              >{{ item.label }}</el-dropdown-item>
            </el-dropdown-menu>
          </el-dropdown>
          <el-tag v-else size="small" type="info">{{ travelStatusLabel(scope.row.travelStatus) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="orderScope === 'hotel'" label="渠道" align="center" prop="channel" min-width="90" />
      <el-table-column v-if="orderScope === 'hotel'" label="客服负责人" align="center" prop="serviceOwner" min-width="105" show-overflow-tooltip />
      <el-table-column v-if="orderScope === 'hotel'" label="服务备注" align="center" prop="serviceRemark" min-width="150" show-overflow-tooltip />
      <el-table-column v-if="orderScope !== 'hotel' && orderScope !== 'activity'" label="是否核销" align="center" prop="isChecked" min-width="85">
        <template slot-scope="scope"><dict-tag v-if="!isActivityOrder(scope.row)" :options="dict.type.common_is_not" :value="scope.row.isChecked" /></template>
      </el-table-column>
      <el-table-column v-if="orderScope !== 'hotel'" label="是否评论" align="center" prop="isComment" min-width="85">
        <template slot-scope="scope"><dict-tag v-if="!isActivityOrder(scope.row)" :options="dict.type.common_is_not" :value="scope.row.isComment" /></template>
      </el-table-column>
      <el-table-column v-if="orderScope !== 'hotel'" :label="orderScope === 'all' ? '业务状态' : '订单状态'" align="center" min-width="90">
        <template slot-scope="scope">
          <el-tag v-if="orderScope === 'all' && scope.row.travelStatus != null" size="small">
            {{ travelStatusLabel(scope.row.travelStatus) }}
          </el-tag>
          <dict-tag v-else :options="dict.type.order_status" :value="scope.row.status" />
        </template>
      </el-table-column>
      <el-table-column label="订单备注" align="center" prop="remark" min-width="140" show-overflow-tooltip />
      <el-table-column label="创建 / 更新" align="center" min-width="190">
        <template slot-scope="scope">
          {{ parseTime(scope.row.createTime, '{y}-{m}-{d}') || '—' }} /
          {{ parseTime(scope.row.updateTime, '{y}-{m}-{d}') || '—' }}
        </template>
      </el-table-column>
      <el-table-column label="操作" align="center" class-name="small-padding fixed-width" fixed="right" width="145">
        <template slot-scope="scope">
          <div class="action-dropdown">
            <template v-if="isActivityOrder(scope.row)">
              <el-button type="text" size="small" v-hasPermi="['system:app_activity_order:query']" @click="handleDetail(scope.row)">详情</el-button>
            </template>
            <template v-else>
              <el-button type="text" size="small" v-hasPermi="['system:app_goods_order:query']" @click="handleDetail(scope.row)">详情</el-button>
            </template>
            <el-dropdown v-if="!isActivityOrder(scope.row)">
              <el-button type="primary" size="small">
                操作<i class="el-icon-arrow-down el-icon--right"></i>
              </el-button>
              <el-dropdown-menu slot="dropdown">
                <el-dropdown-item
                  v-has-permi="['system:app_goods_order:edit']"
                  icon="el-icon-info"
                  @click.native="handleUpdate(scope.row)"
                >修改</el-dropdown-item>
                <el-dropdown-item
                  v-hasPermi="['system:app_goods_order:remove']"
                  icon="el-icon-edit"
                  @click.native="handleDelete(scope.row)"
                >删除</el-dropdown-item>
              </el-dropdown-menu>
            </el-dropdown>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <pagination
      v-show="total>0"
      :total="total"
      :page.sync="queryParams.pageNum"
      :limit.sync="queryParams.pageSize"
      @pagination="getList"
    />

    <el-dialog title="订单详情" :visible.sync="detailOpen" width="min(600px, calc(100vw - 24px))" custom-class="goods-order-detail" append-to-body @close="clearDetail">
      <div v-if="detailLoading" role="status">正在读取订单…</div>
      <div v-else-if="orderDetail" class="order-detail-body">
        <h3>{{ detailGoodsName }}</h3>
        <dl v-if="detailContacts.length" class="order-contact-line" aria-label="联系人信息">
          <div v-for="item in detailContacts" :key="item.label" class="order-contact-item">
            <dt>{{ item.label }}</dt>
            <dd :class="{ 'order-contact-phone': /号|电话/.test(item.label) }">{{ item.value }}</dd>
          </div>
        </dl>
        <p v-else class="order-contact-line order-contact-empty">未记录联系人信息</p>
        <dl class="order-detail-fields">
          <dt>订单号</dt><dd>{{ orderDetail.orderNo || '—' }}</dd>
          <dt>下单时间</dt><dd>{{ parseTime(orderDetail.createTime) || '—' }}</dd>
          <template v-if="orderDetail.signCount != null"><dt>报名人数</dt><dd>{{ orderDetail.signCount }}</dd></template>
          <dt>应付金额</dt><dd>{{ orderDetail.moneyPayable == null ? '—' : '¥' + orderDetail.moneyPayable }}</dd>
          <dt>支付状态</dt><dd><dict-tag v-if="orderDetail.payStatus != null" :options="dict.type.order_pay_status" :value="orderDetail.payStatus" /><span v-else>未记录</span></dd>
          <dt>付款时间</dt><dd>{{ parseTime(orderDetail.payTime) || '—' }}</dd>
          <dt>订单状态</dt><dd><dict-tag :options="dict.type.order_status" :value="orderDetail.status" /></dd>
          <template v-if="orderDetail.remark"><dt>备注</dt><dd>{{ orderDetail.remark }}</dd></template>
        </dl>
      </div>
      <el-empty v-else description="未读取到订单详情" />
      <div slot="footer"><el-button @click="detailOpen = false">关闭</el-button></div>
    </el-dialog>

    <!-- 添加或修改商品订单对话框 -->
    <el-dialog :title="title" :visible.sync="open" width="500px" append-to-body>
      <el-form ref="form" :model="form" :rules="rules" label-width="80px">
        <el-form-item label="用户ID" prop="userId">
          <el-input v-model="form.userId" placeholder="请输入用户ID" />
        </el-form-item>
        <el-form-item v-if="form.orderId != null" label="小程序昵称" label-width="100px">
          {{ form.miniProgramNickname || '未记录' }}
        </el-form-item>
        <el-form-item label="商品ID" prop="goodsId">
          <el-input v-model="form.goodsId" placeholder="请输入商品ID" />
        </el-form-item>
        <el-form-item label="所属分站" prop="deptId">
          <el-input v-model="form.deptId" placeholder="请输入所属分站" />
        </el-form-item>
        <el-form-item label="收货地址" prop="addressId">
          <el-input v-model="form.addressId" type="textarea" placeholder="请输入内容" />
        </el-form-item>
        <el-form-item label="订单号" prop="orderNo">
          <el-input v-model="form.orderNo" placeholder="请输入订单号" />
        </el-form-item>
        <el-form-item label="商品合计金额" prop="moneyTotal">
          <el-input v-model="form.moneyTotal" placeholder="请输入商品合计金额" />
        </el-form-item>
        <el-form-item label="折扣金额" prop="moneyDiscount">
          <el-input v-model="form.moneyDiscount" placeholder="请输入折扣金额" />
        </el-form-item>
        <el-form-item label="商品应付金额" prop="moneyPayable">
          <el-input v-model="form.moneyPayable" placeholder="请输入商品应付金额" />
        </el-form-item>
        <el-form-item label="快递费" prop="moneyExpress">
          <el-input v-model="form.moneyExpress" placeholder="请输入快递费" />
        </el-form-item>
        <el-form-item label="支付状态" prop="payStatus">
          <el-radio-group v-model="form.payStatus">
            <el-radio
              v-for="dict in dict.type.order_pay_status"
              :key="dict.value"
              :label="dict.value"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="支付金额" prop="payMoney">
          <el-input v-model="form.payMoney" placeholder="请输入支付金额" />
        </el-form-item>
        <el-form-item label="支付方式" prop="payType">
          <el-radio-group v-model="form.payType">
            <el-radio
              v-for="dict in dict.type.pay_type"
              :key="dict.value"
              :label="dict.value"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="支付时间" prop="payTime">
          <el-date-picker clearable
            v-model="form.payTime"
            type="date"
            value-format="yyyy-MM-dd"
            placeholder="请选择支付时间">
          </el-date-picker>
        </el-form-item>
        <el-form-item label="商品总数量" prop="goodsCount">
          <el-input v-model="form.goodsCount" placeholder="请输入商品总数量" />
        </el-form-item>
        <el-form-item label="使用优惠券的id集合，逗号分割" prop="couponGotIds">
          <el-input v-model="form.couponGotIds" placeholder="请输入使用优惠券的id集合，逗号分割" />
        </el-form-item>
        <el-form-item label="订单备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" placeholder="请输入内容" />
        </el-form-item>
        <el-form-item label="发货时间" prop="sendTime">
          <el-date-picker clearable
            v-model="form.sendTime"
            type="date"
            value-format="yyyy-MM-dd"
            placeholder="请选择发货时间">
          </el-date-picker>
        </el-form-item>
        <el-form-item label="发货快递名称" prop="sendExpressName">
          <el-input v-model="form.sendExpressName" placeholder="请输入发货快递名称" />
        </el-form-item>
        <el-form-item label="发货快递标识" prop="sendExpressSimple">
          <el-input v-model="form.sendExpressSimple" placeholder="请输入发货快递标识" />
        </el-form-item>
        <el-form-item label="发货快递单号" prop="sendExpressNo">
          <el-input v-model="form.sendExpressNo" placeholder="请输入发货快递单号" />
        </el-form-item>
        <el-form-item label="核销码" prop="checkNum">
          <el-input v-model="form.checkNum" placeholder="请输入核销码" />
        </el-form-item>
        <el-form-item label="是否已核销" prop="isChecked">
          <el-radio-group v-model="form.isChecked">
            <el-radio
              v-for="dict in dict.type.common_is_not"
              :key="dict.value"
              :label="dict.value"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="收货时间" prop="receiveTime">
          <el-date-picker clearable
            v-model="form.receiveTime"
            type="date"
            value-format="yyyy-MM-dd"
            placeholder="请选择收货时间">
          </el-date-picker>
        </el-form-item>
        <el-form-item label="是否已经发放奖励" prop="isAward">
          <el-radio-group v-model="form.isAward">
            <el-radio
              v-for="dict in dict.type.common_is_not"
              :key="dict.value"
              :label="parseInt(dict.value)"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="是否已评论" prop="isComment">
          <el-radio-group v-model="form.isComment">
            <el-radio
              v-for="dict in dict.type.common_is_not"
              :key="dict.value"
              :label="parseInt(dict.value)"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="是否申请取消" prop="isApplyCancel">
          <el-radio-group v-model="form.isApplyCancel">
            <el-radio
              v-for="dict in dict.type.common_is_not"
              :key="dict.value"
              :label="parseInt(dict.value)"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="商户是否已结算" prop="isCash">
          <el-radio-group v-model="form.isCash">
            <el-radio
              v-for="dict in dict.type.common_is_not"
              :key="dict.value"
              :label="parseInt(dict.value)"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="订单状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio
              v-for="dict in dict.type.order_status"
              :key="dict.value"
              :label="dict.value"
            >{{dict.label}}</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <div slot="footer" class="dialog-footer">
        <el-button type="primary" @click="submitForm">确 定</el-button>
        <el-button @click="cancel">取 消</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script>
import Treeselect from '@riophae/vue-treeselect'
import '@riophae/vue-treeselect/dist/vue-treeselect.css'
import { listApp_goods_category } from '@/api/system/app_goods_category'
import { goodsOrderQuery, resetGoodsOrderQuery, orderServices, orderEducationSubjects, orderBusinessLabel, orderContactLine } from '@/utils/goods-order-filters.mjs'
import { exportQuery } from '@/utils/guanjia.mjs'
import { checkPermi } from '@/utils/permission'
import { getApp_activity_order } from '@/api/system/app_activity_order'
import { listApp_goods_order, listCombinedOrders, getApp_goods_order, delApp_goods_order, addApp_goods_order, updateApp_goods_order, updateTravelStatus } from "@/api/system/app_goods_order";
export default {
  name: "App_goods_order",
  components: { Treeselect },
  dicts: ['common_is_not', 'pay_type', 'order_status', 'order_pay_status'],
  data() {
    return {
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
      // 总条数
      total: 0,
      // 商品订单表格数据
      app_goods_orderList: [],
      orderScope: 'all',
      categoryOptions: [],
      categoryRows: [],
      listRequest: 0,
      detailRequest: 0,
      detailOpen: false,
      detailLoading: false,
      orderDetail: null,
      detailGoodsName: '',
      travelStatusOptions: [
        { value: '0', label: '待确认' },
        { value: '1', label: '已确认' },
        { value: '2', label: '已取消' },
        { value: '3', label: '已入住' },
        { value: '4', label: '已离店' },
        { value: '5', label: '已结算' },
        { value: '6', label: '退款中' },
        { value: '7', label: '已退款' }
      ],
      // 弹出层标题
      title: "",
      // 是否显示弹出层
      open: false,
      // 查询参数
      queryParams: {
        pageNum: 1,
        pageSize: 10,
        businessType: null,
        goodsType: null,
        categoryId: null,
        userId: null,
        goodsId: null,
        deptId: null,
        addressId: null,
        goodsName: null,
        orderNo: null,
        createdRange: null,
        orderOrigin: null,
        feishuOrderNo: null,
        channel: null,
        travelBaseName: null,
        moneyTotal: null,
        moneyDiscount: null,
        moneyPayable: null,
        moneyExpress: null,
        payStatus: null,
        payMoney: null,
        payType: null,
        payTime: null,
        goodsCount: null,
        couponGotIds: null,
        sendTime: null,
        sendExpressName: null,
        sendExpressSimple: null,
        sendExpressNo: null,
        checkNum: null,
        isChecked: null,
        receiveTime: null,
        isAward: null,
        isComment: null,
        isApplyCancel: null,
        isCash: null,
        status: null,
        travelStatus: null
      },
      // 表单参数
      form: {},
      // 表单校验
      rules: {
        userId: [
          { required: true, message: "用户ID不能为空", trigger: "blur" }
        ],
        goodsId: [
          { required: true, message: "商品ID不能为空", trigger: "blur" }
        ],
        deptId: [
          { required: true, message: "所属分站不能为空", trigger: "blur" }
        ],
        orderNo: [
          { required: true, message: "订单号不能为空", trigger: "blur" }
        ],
        status: [
          { required: true, message: "订单状态不能为空", trigger: "change" }
        ]
      }
    };
  },
  computed: {
    canViewActivities() { return checkPermi(['system:app_activity_order:list']) },
    serviceEntries() { return orderServices(this.categoryRows).filter(entry => !entry.activity || this.canViewActivities) },
    usesCombinedList() { return this.canViewActivities && (this.orderScope === 'all' || this.orderScope === 'activity') },
    canExportActivities() { return checkPermi(['system:app_activity_order:export']) },
    canExport() {
      return this.orderScope === 'activity'
        ? this.canViewActivities && this.canExportActivities
        : checkPermi(['system:app_goods_order:export'])
    },
    goodsOnlyExport() { return this.orderScope === 'all' && this.usesCombinedList && !this.canExportActivities },
    educationSubjects() { return orderEducationSubjects(this.categoryRows, this.serviceEntries) },
    detailContacts() { return this.orderDetail ? orderContactLine(this.orderDetail) : [] },
    scopedCategoryOptions() {
      const entries = this.serviceEntries.filter(entry => !entry.activity && (this.orderScope === 'all' || entry.scope === this.orderScope))
      return entries.map(entry => {
        const root = this.categoryOptions.find(node => String(node.categoryId) === String(entry.categoryId))
        return root && { ...root, categoryName: entry.label }
      }).filter(Boolean)
    }
  },
  created() {
    listApp_goods_category().then(response => {
      this.categoryRows = response.data || []
      this.categoryOptions = this.handleTree(this.categoryRows, 'categoryId', 'parentId')
      if (this.orderScope !== 'all') this.getList()
    }).catch(() => this.$modal.msgError('商品分类读取失败，请刷新重试'))
    this.getList();
  },
  methods: {
    categoryLabel(row) {
      const entry = this.serviceEntries.find(item => !item.activity && String(item.categoryId) === String(row.categoryId))
      return (entry && entry.label) || row.categoryName || '未分类'
    },
    businessLabel(row) { return orderBusinessLabel(row, this.categoryRows, this.serviceEntries) },
    isActivityOrder(row) { return row?.orderSource === 'activity' },
    orderRowKey(row) { return `${row.orderSource || 'goods'}:${row.orderId}` },
    canSelectGoodsOrder(row) { return !this.isActivityOrder(row) },
    downloadOrders(kind, filename) {
      if (!this.canExport) return
      const combined = this.usesCombinedList && this.canExportActivities
      const filters = exportQuery(goodsOrderQuery(this.queryParams, this.orderScope, this.serviceEntries))
      this.download(`system/app_goods_order/${combined ? 'combined/' : ''}${kind}`, filters, filename)
    },
    handleRosterExport() {
      this.downloadOrders('roster', `报名名单_${Date.now()}.xlsx`)
    },
    clearDetail() {
      this.detailRequest++
      this.orderDetail = null
      this.detailGoodsName = ''
      this.detailLoading = false
    },
    async handleDetail(row) {
      const request = ++this.detailRequest
      this.detailOpen = true
      this.detailLoading = true
      this.orderDetail = null
      this.detailGoodsName = row.goodsName || row.travelBaseName || '商品订单'
      try {
        const activity = this.isActivityOrder(row)
        const response = await (activity ? getApp_activity_order : getApp_goods_order)(row.orderId)
        if (this.detailOpen && request === this.detailRequest) {
          const detail = response.data
          this.orderDetail = detail && activity
            ? { ...detail, contactName: detail.signName, contactPhone: detail.signMobile }
            : detail
        }
      } catch (error) {
        // The request interceptor reports failed reads.
      } finally {
        if (request === this.detailRequest) this.detailLoading = false
      }
    },
    /** 查询商品订单列表 */
    normalizeCategory(node) {
      return { id: node.categoryId, label: node.categoryName, children: node.children && node.children.length ? node.children : undefined }
    },
    getList() {
      const request = ++this.listRequest
      this.loading = true
      const listOrders = this.usesCombinedList ? listCombinedOrders : listApp_goods_order
      listOrders(goodsOrderQuery(this.queryParams, this.orderScope, this.serviceEntries)).then(response => {
        if (request !== this.listRequest) return
        this.app_goods_orderList = response.rows
        this.total = response.total
      }).catch(() => {
        if (request === this.listRequest) { this.app_goods_orderList = []; this.total = 0 }
      }).finally(() => { if (request === this.listRequest) this.loading = false })
    },
    // 取消按钮
    cancel() {
      this.open = false;
      this.reset();
    },
    // 表单重置
    reset() {
      this.form = {
        orderId: null,
        userId: null,
        goodsId: null,
        deptId: null,
        addressId: null,
        orderNo: null,
        moneyTotal: null,
        moneyDiscount: null,
        moneyPayable: null,
        moneyExpress: null,
        payStatus: null,
        payMoney: null,
        payType: null,
        payTime: null,
        goodsCount: null,
        couponGotIds: null,
        remark: null,
        sendTime: null,
        sendExpressName: null,
        sendExpressSimple: null,
        sendExpressNo: null,
        checkNum: null,
        isChecked: null,
        receiveTime: null,
        isAward: null,
        isComment: null,
        isApplyCancel: null,
        isCash: null,
        createTime: null,
        updateTime: null,
        status: null
      };
      this.resetForm("form");
    },
    /** 搜索按钮操作 */
    handleQuery() {
      this.queryParams.pageNum = 1;
      this.getList();
    },
    handleOrderScopeChange() {
      this.ids = []
      this.single = true
      this.multiple = true
      this.queryParams = resetGoodsOrderQuery(this.queryParams)
      this.getList()
    },
    maskPhone(phone) {
      const value = String(phone || '')
      if (!value) {
        return '—'
      }
      if (value.length < 7) {
        return '已记录'
      }
      return `${value.slice(0, 3)}****${value.slice(-4)}`
    },
    displayCount(value) {
      return value === null || value === undefined ? '—' : value
    },
    stayNights(row) {
      if (row.interCount !== null && row.interCount !== undefined) {
        return row.interCount
      }
      if (!row.checkInDate || !row.checkOutDate) {
        return null
      }
      const millisecondsPerDay = 24 * 60 * 60 * 1000
      const nights = Math.round((new Date(row.checkOutDate) - new Date(row.checkInDate)) / millisecondsPerDay)
      return nights >= 0 ? nights : null
    },
    roomNights(row) {
      const nights = this.stayNights(row)
      if (row.roomCount === null || row.roomCount === undefined || nights === null) {
        return null
      }
      return row.roomCount * nights
    },
    travelStatusLabel(status) {
      const option = this.travelStatusOptions.find(item => item.value === status);
      return option ? option.label : '未知状态';
    },
    nextTravelStatuses(status) {
      const transitions = {
        '1': ['3'],
        '3': ['4'],
        '4': ['5']
      };
      const targets = transitions[status] || [];
      return this.travelStatusOptions.filter(item => targets.includes(item.value));
    },
    handleTravelStatusChange(row, travelStatus) {
      updateTravelStatus(row.orderId, travelStatus).then(() => {
        this.$modal.msgSuccess('旅居状态已更新');
        this.getList();
      });
    },
    /** 重置按钮操作 */
    resetQuery() {
      this.queryParams = resetGoodsOrderQuery(this.queryParams)
      this.handleQuery();
    },
    // 多选框选中数据
    handleSelectionChange(selection) {
      this.ids = selection.filter(this.canSelectGoodsOrder).map(item => item.orderId)
      this.single = this.ids.length !== 1
      this.multiple = !this.ids.length
    },
    /** 新增按钮操作 */
    handleAdd() {
      this.reset();
      this.open = true;
      this.title = "添加商品订单";
    },
    /** 修改按钮操作 */
    handleUpdate(row) {
      if (this.isActivityOrder(row)) return
      this.reset();
      const orderId = row.orderId || this.ids
      getApp_goods_order(orderId).then(response => {
        this.form = response.data;
        this.open = true;
        this.title = "修改商品订单";
      });
    },
    /** 提交按钮 */
    submitForm() {
      this.$refs["form"].validate(valid => {
        if (valid) {
          if (this.form.orderId != null) {
            const payload = { ...this.form };
            delete payload.miniProgramNickname;
            delete payload.buyerPhone;
            updateApp_goods_order(payload).then(response => {
              this.$modal.msgSuccess("修改成功");
              this.open = false;
              this.getList();
            });
          } else {
            addApp_goods_order(this.form).then(response => {
              this.$modal.msgSuccess("新增成功");
              this.open = false;
              this.getList();
            });
          }
        }
      });
    },
    /** 删除按钮操作 */
    handleDelete(row) {
      if (this.isActivityOrder(row)) return
      const orderIds = row.orderId || this.ids;
      this.$modal.confirm('是否确认删除商品订单编号为"' + orderIds + '"的数据项？').then(function() {
        return delApp_goods_order(orderIds);
      }).then(() => {
        this.getList();
        this.$modal.msgSuccess("删除成功");
      }).catch(() => {});
    },
    /** 导出按钮操作 */
    handleExport() {
      this.downloadOrders('export', `订单数据_${Date.now()}.xlsx`)
    }
  }
};
</script>

<style scoped>
.order-category-select { width: 220px; max-width: 100%; }
.order-date-select { width: 270px; max-width: 100%; }
.order-detail-body { overflow-wrap: anywhere; }
.order-detail-body h3 { margin: 0 0 12px; color: #303133; line-height: 1.4; }
.order-contact-line { display: flex; flex-wrap: wrap; align-items: baseline; gap: 8px 18px; margin: 0; padding: 10px 12px; background: #f5f7fa; border-radius: 6px; }
.order-contact-item { display: flex; align-items: baseline; gap: 6px; max-width: 100%; min-width: 0; }
.order-contact-item dt { flex: 0 0 auto; color: #606266; }
.order-contact-item dd { min-width: 0; margin: 0; color: #303133; font-weight: 500; }
.order-contact-phone { font-variant-numeric: tabular-nums; }
.order-contact-empty { color: #606266; }
.order-detail-fields { display: grid; grid-template-columns: 80px minmax(0, 1fr); gap: 12px; margin: 16px 0 0; }
.order-detail-fields dt { color: #606266; }
.order-detail-fields dd { margin: 0; }
</style>
