<template>
	<view class="page_view" :class="[displayModeClass, { 'travel-mode': isTravelTab, 'activity-mode': isActivityTab, 'education-mode': isEducationTab }]">
		<u-navbar class="weapp-nav-box service-nav" :class="{ 'activity-mode': isActivityTab }" :is-back="false" :background="{ background: '#ffffff' }" :border-bottom="false">
			<view class="slot-wrap home-brand">
				<image v-if="brandLogoDisplay" class="brand-logo" :src="brandLogoDisplay" mode="aspectFit" />
				<text class="brand-title">逸享荟康养</text>
			</view>
		</u-navbar>
		<view class="head-info">
			<view class="head-search">
				<view class="search" :aria-disabled="isYunnanPreparing" @click="searchFn">
					<u-icon name="search" color="#8a8a8a" size="32" />
					<text class="search-text">{{ searchPlaceholder }}</text>
				</view>
				<view class="cart-entry" v-if="isYunnanGoodsTab && !isYunnanPreparing" @click="openCart"><u-icon name="shopping-cart" color="#701018" size="36" /><text>购物车</text></view>
			</view>
		</view>

		<view class="switcher">
			<view
				class="switcher-item"
				:class="{ active: isTravelTab }"
				@click="switchToTravel"
			>
				<image class="switcher-icon" src="/static/navigation-icons/service-travel.png" mode="aspectFit" />
				<text>全国旅居</text>
			</view>
			<view
				class="switcher-item"
				:class="{ active: isActivityTab }"
				@click="switchToActivity"
			>
				<image class="switcher-icon" src="/static/navigation-icons/service-activity.png" mode="aspectFit" />
				<text>聚会活动</text>
			</view>
			<view
				class="switcher-item"
				:class="{ active: isEducationTab }"
				@click="switchToEducation"
			>
				<image class="switcher-icon" src="/static/navigation-icons/service-education.png" mode="aspectFit" />
				<text>芳华学院</text>
			</view>
		</view>

		<view class="page_body_view">
			<view v-if="isYunnanPreparing" class="yunnan-preparing-mask" @tap.stop @touchmove.stop.prevent>
				<u-icon name="clock" color="#701018" size="72" />
				<text>板块正在准备中，敬请期待</text>
			</view>
			<block v-else>
			<scroll-view
				class="category-rail"
				:scroll-y="!isSeniorMode"
				:scroll-x="isSeniorMode"
				:show-scrollbar="false"
				:style="categoryScrollStyle"
			>
				<view
					class="category-item"
					:class="{ active: goodsCatrgorySelect == item.categoryId }"
					v-for="(item, index) in goodsCatrgoryList"
					:key="index"
					@click="menuFn(item)"
				>
					{{ item.categoryName }}
				</view>
			</scroll-view>
			<scroll-view
				class="body_goods_view"
				:key="navbarSelect + ':' + goodsCatrgorySelect + ':' + searchKeyword"
				scroll-y
				@scrolltolower="loadMoreCards"
				lower-threshold="200"
				:show-scrollbar="false"
				:style="goodsScrollStyle"
			>
				<view v-if="loading && isListEmpty" class="goods_empty_view" aria-live="polite">加载中…</view>
				<view v-if="contentError" class="content-error" aria-live="polite">
					<text>{{ contentError }}</text>
					<button class="retry-button" @click="loadContentList" :disabled="loading">重新加载</button>
				</view>
				<block v-if="isEducationTab">
					<view class="course-hero" v-if="showEducationHero && goodsCatrgorySelect !== 'ended'">
						<text class="eyebrow">张庙街道老年学校 · 2026秋季</text>
						<view class="hero-title">线下小班课程报名</view>
						<text class="hero-desc">每门课程每周一次，一学期共10次课。线下授课，小班授课（≤18人）。招满10人开班，2026年9月开课。报名时间为2026年06月23日起至课程开课。</text>
					</view>
					<view class="stay-card" v-for="item in visibleGoodsList" :key="item.goodsId" @click="goodsFn(item)">
						<image :src="mediaUrl(item.image)" mode="aspectFill" lazy-load @error="onCatalogImageError(item.image)" />
						<view class="listing-body">
							<view class="card-title">{{ item.goodsName }} <text class="course-ended" v-if="goodsCatrgorySelect === 'ended'">已结束</text></view>
							<view class="meta" v-if="item.summary">{{ item.summary }}</view>
							<view class="tags" v-if="item.tagList && item.tagList.length">
								<text class="outline-chip" v-for="(tag, tagIndex) in item.tagList.slice(0, 3)" :key="tagIndex">{{ tag }}</text>
							</view>
							<view class="price-row">
								<text class="price">{{ currencySymbol }}{{ item.price }}</text>
								<text class="course-sales" v-if="item.paidSignupCount !== null">已售 {{ item.paidSignupCount }} 人</text>
								<view class="btn-primary">{{ labels.viewCourse }}</view>
							</view>
						</view>
					</view>
					<view class="goods_empty_view" v-if="!loading && !contentError && isListEmpty">
						<text class="goods_empty_text">{{ emptyListText }}</text>
					</view>
				</block>
				<block v-else-if="!isActivityTab">
					<view class="goods_empty_view" v-if="!loading && !contentError && isListEmpty">
						<text class="goods_empty_text">{{ emptyListText }}</text>
					</view>
					<view class="stay-card travel-card" v-for="item in visibleGoodsList" :key="item.goodsId" @click="goodsFn(item)">
						<image :src="mediaUrl(item.image)" mode="aspectFill" lazy-load @error="onCatalogImageError(item.image)" />
						<view class="listing-body">
							<view class="card-title">{{ item.goodsName }}</view>
							<view class="base-facts" v-if="item.catalogFacts">{{ item.catalogFacts }}</view>
							<view class="meta" v-if="item.listingSummary">{{ item.listingSummary }}</view>
							<view class="tags" v-if="item.tagList && item.tagList.length">
								<text class="outline-chip" v-for="(tag, tagIndex) in item.tagList" :key="tagIndex">{{ tag }}</text>
							</view>
							<view class="price-row">
								<view class="catalog-price"><text class="price">¥{{ catalogPriceParts(item).amount }}</text><text class="price-suffix">{{ catalogPriceParts(item).suffix }}</text></view>
								<view class="btn-primary">查看详情</view>
							</view>
						</view>
					</view>
				</block>
				<block v-else>
					<view class="goods_empty_view" v-if="!loading && !contentError && isListEmpty">
						<text class="goods_empty_text">{{ emptyListText }}</text>
					</view>
					<view class="listing-card" v-for="item in visibleActivityList" :key="item.activityId" @click.stop="activityDetailFn(item)">
						<image
							v-if="item.activityCover && !item._coverFailed"
							:src="mediaUrl(item.activityCover)"
							mode="aspectFill"
							lazy-load
							@error="onActivityCoverError(item)"
						/>
						<view v-else-if="item.activityCover" class="cover-placeholder">暂无封面</view>
						<view class="listing-body">
							<view class="card-title">{{ item.activityName }}</view>
							<view class="activity-meta">
								<view class="activity-meta-row">
									<view class="activity-label">
										<u-icon name="clock" color="#701018" size="24" />
										<text>时间</text>
									</view>
									<text class="activity-value">{{ item.activityTime }}</text>
								</view>
								<view class="activity-meta-row">
									<view class="activity-label">
										<u-icon name="map" color="#701018" size="24" />
										<text>地址</text>
									</view>
									<text class="activity-value">{{ item.address }}</text>
								</view>
								<view class="activity-meta-row">
									<view class="activity-label">
										<u-icon name="account" color="#701018" size="24" />
										<text>已报人数</text>
									</view>
									<text class="activity-value accent">{{ activitySignupText(item) }}</text>
								</view>
							</view>
							<view class="price-row">
								<view class="price-left">
									<text class="free-tag" v-if="isActivityFree(item)">免费</text>
									<template v-else>
										<text class="price">￥{{ getActivityPrice(item) }}</text>
										<text class="fee-note">/ 人</text>
									</template>
								</view>
								<view
									class="btn-primary"
									@click.stop="activityDetailFn(item)"
								>查看详情</view>
							</view>
						</view>
					</view>
				</block>
			</scroll-view>
			</block>
		</view>
		<TabBar ref="tabsBar" class="tabs-bar" :tabBarShow="1"></TabBar>
		<AuthProfilePopup ref="authProfilePopup" />
	</view>
</template>

<script>
	import TabBar from '@/components/TabBar/TabBar.vue'
	import AuthProfilePopup from '@/components/AuthProfilePopup/AuthProfilePopup.vue'
	import LocationService from '@/utils/location'
	import { parseInvitePageOptions } from '@/utils/invite'
	import sharePageMixin from '@/utils/sharePageMixin'
	import { bindPageAuthPopup, runWithAuth } from '@/utils/login'
	import { getSite } from '@/api/index'
	import {
		AD_POSITION,
		AD_FALLBACK,
		loadAdImageUrl
	} from '@/utils/adAsset'
	import {
		getCatalogCategories as getGoodsCatrgorys,
		getCatalogGoods as getGoodsList,
		getCatalogActivities as getActivityList,
		getCatalogActivityCategories as getActivityCategoryList
	} from '@/utils/catalogRequests'
	import { catalogImageUrl, catalogImageKey } from '@/utils/catalogImage'
	import { parseCourseMeta } from '@/utils/courseMeta'
	import { getCourseSignupPhase } from '@/utils/courseSignup'
	import { compactListingText, catalogPriceParts, travelCatalogOverview } from '@/utils/travelPresentation'
	import {
		getTravelCategoryRows,
		isVisibleCatalogGoods,
		isVisibleTravelGoods
	} from '@/utils/travelCatalog'
	export default {
		mixins: [sharePageMixin],
		components: {
			TabBar,
			AuthProfilePopup,
		},
		computed: {
			visibleGoodsList() { return this.goodsList.slice(0, this.visibleCardCount) },
			visibleActivityList() { return this.activityList.slice(0, this.visibleCardCount) },
			currentNavbarItem() {
				return this.navbarList.find(v => v.categoryId == this.navbarSelect) || null
			},
			isTravelTab() {
				const item = this.currentNavbarItem
				return !!(item && item.categoryName === '全国旅居')
			},
			isEducationTab() {
				const item = this.currentNavbarItem
				return !!(item && ['老年教育', '芳华学院'].includes(item.categoryName))
			},
			isActivityTab() {
				const item = this.currentNavbarItem
				return !!(item && item.linkType === 'activity')
			},
			isYunnanGoodsTab() {
				const item = this.currentNavbarItem
				return !!(item && ['云南好物', '云野好物'].includes(String(item.categoryName || '').trim()))
			},
			isYunnanPreparing() { return this.isYunnanGoodsTab },
			isListEmpty() {
				return this.isActivityTab ? this.activityList.length === 0 : this.goodsList.length === 0
			},
			emptyListText() {
				if (this.isActivityTab) return '暂无活动'
				if (this.isEducationTab) return this.goodsCatrgorySelect === 'ended' ? '暂无已结束的课程' : '暂无课程'
				return '暂无商品'
			},
			searchPlaceholder() {
				if (this.isYunnanPreparing) return '云南好物准备中'
				if (this.isActivityTab) return '搜索活动'
				if (this.isEducationTab) return '搜索课程'
				return '搜索热门商品'
			},
			scrollViewStyle() {
				const height = Number(this.bodyScrollHeight)
				const safeHeight = Number.isFinite(height) && height > 0 ? height : 400
				return { height: safeHeight + 'px' }
			},
			categoryScrollStyle() {
				return 'height:' + (this.isSeniorMode ? '56px' : this.scrollViewStyle.height)
			},
			goodsScrollStyle() {
				return 'height:' + (this.isSeniorMode ? Math.max(120, this.bodyScrollHeight - 56) + 'px' : this.scrollViewStyle.height)
			},
			brandLogoDisplay() {
				return this.brandLogoUrl || AD_FALLBACK.BRAND_LOGO
			}
		},
		data() {
			return {
				host: this.$host,
				visibleCardCount: 12,
				failedCatalogImages: {},
				contentRequestId: 0,
				loading: false,
				contentError: '',
				siteData: null,
				navbarList: [],
				navbarSelect: 0,
				goodsCatrgoryList: [],
				goodsCatrgorySelect: 0,
				goodsList: [],
				activityList: [],
				pendingSubCls: null,
				searchKeyword: '',
				bodyScrollHeight: 0,
				brandLogoUrl: '',
				travelGoodsRows: [],
				travelGoodsLoaded: false,
				showEducationHero: false,
				currencySymbol: '\uFFE5',
				labels: {
					viewCourse: '\u67e5\u770b\u8bfe\u7a0b'
				}
			};
		},
		onLoad(options) {
			parseInvitePageOptions(options)
			if (options && options.cls) {
				uni.setStorageSync('currentCls', options.cls)
			}
			if (uni.getStorageSync('cls')) {
				this.navbarList = this.visibleServiceNavbars(uni.getStorageSync('cls'))
				if (this.navbarList.length > 0) {
					const cls = uni.getStorageSync('currentCls')
					const matched = cls ? this.navbarList.find(v => v.categoryId == cls) : null
					this.navbarSelect = matched ? matched.categoryId : this.navbarList[0].categoryId
				}
			}
		},
		onReady() {
			uni.hideTabBar()
			this.setBodyScrollHeight()
		},
		onShow() {
			bindPageAuthPopup(this)
			if (!this.brandLogoUrl) {
				this.loadBrandLogo()
			}
			this.syncNavbarListFromCache()
			const requestedCategoryName = uni.getStorageSync('currentClsName')
			if (requestedCategoryName) {
				uni.removeStorageSync('currentClsName')
				const requested = this.navbarList.find(item => (
					String(item.categoryName || '').trim().replace('云野好物', '云南好物') === String(requestedCategoryName).trim()
				))
				if (requested) {
					this.applyNavbarItem(requested)
					return
				}
			}
			this.syncSiteDisplay()
			this.$nextTick(() => {
				this.setBodyScrollHeight()
			})
			if (this.navbarList.length === 0) {
				this.loadContentList()
				return
			}

			const keyword = uni.getStorageSync('searchKeyword')
			const hasKeyword = keyword != null && keyword !== ''
			if (hasKeyword) {
				uni.removeStorageSync('searchKeyword')
			}

			const subCls = uni.getStorageSync('currentSubCls')
			const cls = uni.getStorageSync('currentCls')
			const hasCls = cls != null && cls !== ''
			const hasSubCls = subCls != null && subCls !== ''

			if (hasKeyword) {
				this.searchKeyword = keyword
				const travelNav = this.navbarList.find(v => v.categoryName === '全国旅居') || this.navbarList[0]
				if (travelNav) {
					if (hasCls) uni.removeStorageSync('currentCls')
					if (hasSubCls) uni.removeStorageSync('currentSubCls')
					this.pendingSubCls = 0
					this.applyNavbarItem(travelNav, true)
					return
				}
			}

			if (hasCls || hasSubCls) {
				if (hasCls) uni.removeStorageSync('currentCls')
				if (hasSubCls) uni.removeStorageSync('currentSubCls')

				if (hasCls) {
					const matched = this.navbarList.find(v => v.categoryId == cls)
					if (matched) {
						this.pendingSubCls = hasSubCls ? subCls : null
						this.applyNavbarItem(matched)
						return
					}
				}

				if (hasSubCls) {
					if (subCls === 0 || subCls === '0') {
						const travelNav = this.navbarList.find(v => v.categoryName === '全国旅居') || this.navbarList[0]
						if (travelNav) {
							this.pendingSubCls = 0
							this.applyNavbarItem(travelNav)
							return
						}
					}
					const allCategories = uni.getStorageSync('cls') || []
					const subCat = allCategories.find(v => String(v.categoryId) === String(subCls))
					if (subCat && subCat.parentId != 0) {
						const parentNav = this.navbarList.find(v => v.categoryId == subCat.parentId)
						if (parentNav) {
							this.pendingSubCls = subCls
							this.applyNavbarItem(parentNav)
							return
						}
					}
				}
			}

			if (this.loading) return
			if (!this.goodsCatrgoryList.length) {
				if (this.isActivityTab) {
					const item = this.navbarList.find(v => v.categoryId == this.navbarSelect)
					this.getActivityCategoryFn((item && item.linkId) || 0)
				} else {
					this.getGoodsCatrgoryFn(this.navbarSelect)
				}
			} else if (!this.loading && (this.isListEmpty || this.isActivityTab || this.isEducationTab)) {
				this.loadContentList()
			}
		},
		methods: {
			catalogPriceParts,
			activitySignupText(item) {
				const count = Number(item.signCount || item.signcount) || 0
				const max = Number(item.maxCount)
				return Number.isFinite(max) && max > 0 ? `${count} / ${max} 人` : `${count} 人 · 不限人数`
			},
			loadMoreCards() {
				this.visibleCardCount = Math.max(12, Math.min(this.visibleCardCount + 12, Math.max(this.goodsList.length, this.activityList.length)))
			},
			onCatalogImageError(path) {
				const key = catalogImageKey(path, this.host)
				if (!this.failedCatalogImages[key]) this.$set(this.failedCatalogImages, key, true)
			},
			openCart() {
				if (this.isYunnanPreparing) return
				runWithAuth(this, ok => { if (ok) uni.navigateTo({url:'/packagesMall/cart/cart'}) })
			},
			mediaUrl(path) {
				if (!path) return ''
				return catalogImageUrl(path, this.host, this.failedCatalogImages)
			},
			getShareConfig() {
				const item = this.currentNavbarItem
				const displayName = this.isEducationTab ? '芳华学院' : (item && item.categoryName)
				return {
					title: displayName ? `逸享荟${displayName}` : '逸享荟康养服务',
					path: '/pages/classify/classify',
					query: { cls: this.navbarSelect }
				}
			},
			async loadBrandLogo() {
				this.brandLogoUrl = await loadAdImageUrl(AD_POSITION.BRAND_LOGO, this.host)
			},
			visibleServiceNavbars(categories) {
				return (Array.isArray(categories) ? categories : []).filter(item => (
					item && item.parentId == 0 && (
						['全国旅居', '老年教育', '芳华学院', '聚会活动'].includes(String(item.categoryName || '').trim())
						|| item.linkType === 'activity'
					)
				))
			},
			setVisibleServiceNavbars(categories) {
				this.navbarList = this.visibleServiceNavbars(categories)
				if (!this.navbarList.some(item => item.categoryId == this.navbarSelect)) {
					this.navbarSelect = this.navbarList.length ? this.navbarList[0].categoryId : 0
				}
			},
			syncNavbarListFromCache() {
				const cls = uni.getStorageSync('cls') || []
				if (!cls.length) return
				this.setVisibleServiceNavbars(cls)
				if (!this.navbarSelect && this.navbarList.length > 0) {
					this.navbarSelect = this.navbarList[0].categoryId
				}
			},
			refreshNavbarListFromApi() {
				return getGoodsCatrgorys({
					status: 1
				}).then(res => {
					const data = res.data || []
					uni.setStorageSync('cls', data)
					this.setVisibleServiceNavbars(data)
					return this.navbarList
				})
			},
			buildGoodsListItem(item) {
				let tagList = []
				let image = ''
				if (item.tags) {
					tagList = item.tags.split(/[,，|]/)
						.map(tag => tag.trim())
						.filter(tag => tag && !['云野集', '云南好物'].includes(tag))
				}
				if (item.goodsImages) {
					image = item.goodsImages.split(',')[0]
				} else if (item.goodsCover) {
					image = item.goodsCover
				}
				const overview = travelCatalogOverview(item)
				if (item.goodsType === 'hotel') tagList = overview.tags
				const ext = item.educationExt || {}
				const courseMeta = parseCourseMeta(item.description)
				return {
					goodsId: item.goodsId,
					goodsName: item.goodsName,
					tagList,
					catalogFacts: overview.facts,
					image,
					price: item.vipPrice || item.price,
					paidSignupCount: item.paidSignupCount != null && Number.isFinite(Number(item.paidSignupCount))
						? Math.max(0, Math.floor(Number(item.paidSignupCount))) : null,
					unit: item.unit,
					goodsType: item.goodsType,
					description: item.description,
					listingSummary: compactListingText(item.description),
					summary: courseMeta.summary,
					courseTime: ext.courseTime || courseMeta.time,
					coursePlace: ext.coursePlace || courseMeta.place,
					courseTeacher: ext.teacherName || courseMeta.teacher
				}
			},
			setBodyScrollHeight() {
				this.$nextTick(() => {
					const query = uni.createSelectorQuery().in(this)
					// 用 page_body_view 顶部位置算剩余视口，避免用自身 height 形成循环测量
					query.select('.page_body_view').boundingClientRect()
					query.exec((res) => {
						const bodyRect = res && res[0]
						const windowInfo = uni.getWindowInfo ? uni.getWindowInfo() : uni.getSystemInfoSync()
						const windowHeight = Number(windowInfo.windowHeight) || 0
						const inset = (windowInfo.safeAreaInsets && windowInfo.safeAreaInsets.bottom) || 0
						const tabBarH = this.isSeniorMode ? 80 + inset : uni.upx2px(118)
						let available = 0
						if (bodyRect && Number.isFinite(bodyRect.top)) {
							available = windowHeight - bodyRect.top - tabBarH
						} else {
							available = windowHeight - uni.upx2px(88) - uni.upx2px(92) - uni.upx2px(84) - tabBarH - uni.upx2px(24)
						}
						this.bodyScrollHeight = Math.max(Math.floor(available), 240)
					})
				})
			},
			buildActivitySideList(rows) {
				const list = [{
					categoryId: 0,
					categoryName: '全部'
				}]
				;(rows || []).forEach(item => {
					list.push({
						categoryId: item.categoryId,
						categoryName: item.categoryName
					})
				})
				list.push({
					categoryId: 'ended',
					categoryName: '已结束'
				})
				return list
			},
			onActivityCoverError(item) {
				if (!item) return
				const key = catalogImageKey(item.activityCover, this.host)
				const originalUrl = /^https?:\/\//.test(item.activityCover) ? item.activityCover : this.host + item.activityCover
				if (!this.failedCatalogImages[key] && this.mediaUrl(item.activityCover) !== originalUrl) {
					this.onCatalogImageError(item.activityCover)
					return
				}
				this.$set(item, '_coverFailed', true)
			},
			switchToTravel() {
				if (this.isTravelTab) return
				const item = this.navbarList.find(v => v.categoryName === '全国旅居')
					|| this.navbarList.find(v => v.linkType !== 'activity' && v.categoryName !== '老年教育')
				if (item) this.applyNavbarItem(item)
			},
			switchToActivity() {
				if (this.isActivityTab) return
				const item = this.navbarList.find(v => v.linkType === 'activity')
					|| this.navbarList.find(v => v.categoryName === '聚会活动')
					|| this.navbarList.find(v => String(v.categoryName || '').trim() === '聚会活动')
				if (item) this.applyNavbarItem(item)
			},
			switchToEducation() {
				if (this.isEducationTab) return
				this.syncNavbarListFromCache()
				const applyEducation = () => {
					const item = this.navbarList.find(v => ['老年教育', '芳华学院'].includes(v.categoryName))
					if (item) {
						this.applyNavbarItem(item)
						return true
					}
					return false
				}
				if (applyEducation()) return
				this.refreshNavbarListFromApi().then(() => {
					if (!applyEducation()) {
						uni.showToast({
							title: '未找到芳华学院分类',
							icon: 'none'
						})
					}
				}).catch(() => {
					uni.showToast({
						title: '未找到芳华学院分类',
						icon: 'none'
					})
				})
			},
			async syncSiteDisplay() {
				let site = uni.getStorageSync('site')
				if (!site) {
					await this.getCurrentLocationFn()
				} else {
					this.siteData = site
				}
			},
			switchSiteFn() {
				const site = this.siteData || uni.getStorageSync('site')
				if (!site || !site.deptId) {
					uni.showToast({
						title: '正在获取定位，请稍后再试',
						icon: 'none'
					})
					return
				}
				uni.navigateTo({
					url: `/packagesPublic/site/index?id=${site.deptId}`
				})
			},
			async getCurrentLocationFn() {
				try {
					const { latitude, longitude } = await LocationService.getLocation()
					const { data } = await getSite({ lat: latitude, lng: longitude })
					this.siteData = data
					uni.setStorageSync('site', data)
				} catch (error) {
					console.error('定位错误:', error)
				}
			},
			applyNavbarItem(item, keepSearch = false) {
				if (!this.visibleServiceNavbars([item]).length) return
				this.contentRequestId += 1
				this.visibleCardCount = 12
				this.goodsList = []
				this.activityList = []
				this.navbarSelect = item.categoryId
				this.goodsCatrgorySelect = 0
				this.loading = false
				this.contentError = ''
				this.travelGoodsRows = []
				this.travelGoodsLoaded = false
				if (!keepSearch) {
					this.searchKeyword = ''
				}
				if (item.linkType === 'activity') {
					this.goodsList = []
					this.getActivityCategoryFn(item.linkId || 0)
				} else {
					this.activityList = []
					this.getGoodsCatrgoryFn(item.categoryId)
				}
				this.$nextTick(() => {
					this.setBodyScrollHeight()
				})
			},
			searchFn() {
				if (this.isYunnanPreparing) return
				uni.navigateTo({
					url: '/packagesMall/search/search'
				})
			},
			navbarFn(data) {
				this.applyNavbarItem(data)
			},
			async getGoodsCatrgoryFn(id) {
				const requestId = this.contentRequestId
				this.goodsCatrgoryList = []
				if (this.isYunnanPreparing) { this.goodsList = []; this.loading = false; return }
				try {
					this.loading = true
					this.contentError = ''
					const categoryRequest = getGoodsCatrgorys({
						parentId: id,
						status: 1
					})
					const [categoryResponse, goodsResponse] = this.isTravelTab
						? await Promise.all([
							categoryRequest,
							getGoodsList({ categoryId: id, ignoreSite: true })
						])
						: [await categoryRequest, null]
					if (requestId !== this.contentRequestId || String(id) !== String(this.navbarSelect)) return
					let categoryRows = categoryResponse.data || []
					if (this.isTravelTab) {
						this.travelGoodsRows = (goodsResponse.data || []).filter(isVisibleTravelGoods)
						this.travelGoodsLoaded = true
						const allCategories = uni.getStorageSync('cls') || []
						categoryRows = getTravelCategoryRows(
							allCategories,
							this.travelGoodsRows
						).map(row => row.category)
					}
					this.goodsCatrgoryList = this.isEducationTab
						? this.buildActivitySideList(categoryRows)
						: [{ categoryId: 0, categoryName: '全部' }, ...categoryRows]
					const pending = this.pendingSubCls
					this.pendingSubCls = null
					if (pending != null && pending !== '') {
						if (pending === 0 || pending === '0') {
							this.goodsCatrgorySelect = 0
						} else {
							const matched = this.goodsCatrgoryList.find(
								v => String(v.categoryId) === String(pending)
							)
							if (matched) {
								this.goodsCatrgorySelect = matched.categoryId
							}
						}
					}
					this.getGoodsListFn()
				} catch (err) {
					if (requestId !== this.contentRequestId) return
					console.log('getGoodsCatrgorys', err)
					this.goodsCatrgoryList = this.isEducationTab
						? this.buildActivitySideList([])
						: [{ categoryId: 0, categoryName: '全部' }]
					this.getGoodsListFn()
				} finally {
					this.setBodyScrollHeight()
				}
			},
			getActivityCategoryFn(parentId) {
				const requestId = this.contentRequestId
				this.goodsCatrgoryList = []
				this.loading = true
				this.contentError = ''
				getActivityCategoryList({
					parentId: parentId || 0
				}).then(res => {
					if (requestId !== this.contentRequestId) return
					this.goodsCatrgoryList = this.buildActivitySideList(res.data)
					this.getActivityListFn()
				}).catch(err => {
					if (requestId !== this.contentRequestId) return
					console.log('getActivityCategoryList', err)
					this.goodsCatrgoryList = this.buildActivitySideList([])
					this.getActivityListFn()
				}).finally(() => {
					this.setBodyScrollHeight()
				})
			},
			async loadContentList() {
				if (!this.navbarList.length) {
					this.loading = true
					this.contentError = ''
					try {
						await this.refreshNavbarListFromApi()
						if (!this.navbarList.length) throw new Error('暂时没有可用服务')
						this.applyNavbarItem(this.navbarList[0])
					} catch (error) {
						this.contentError = '服务分类加载失败，请重试'
						this.loading = false
					}
					return
				}
				if (this.isActivityTab) {
					return this.getActivityListFn()
				} else {
					return this.getGoodsListFn()
				}
			},
			getGoodsListFn() {
				if (this.isYunnanPreparing) { this.goodsList = []; this.loading = false; return }
				if (!this.navbarSelect) return
				const requestId = ++this.contentRequestId
				this.loading = true
				this.contentError = ''
				const endedCourses = this.isEducationTab && this.goodsCatrgorySelect === 'ended'
				const categoryId = this.goodsCatrgorySelect == 0 || endedCourses
					? this.navbarSelect
					: this.goodsCatrgorySelect
				const params = {
					categoryId,
					ignoreSite: true
				}
				const keyword = String(this.searchKeyword || '').trim()
				if (keyword) {
					params.goodsName = keyword
				}
				if (this.isTravelTab && this.travelGoodsLoaded && !keyword) {
					const rows = this.goodsCatrgorySelect == 0
						? this.travelGoodsRows
						: this.travelGoodsRows.filter(item => (
							String(item.categoryId) === String(this.goodsCatrgorySelect)
						))
					this.goodsList = rows.map(this.buildGoodsListItem)
					this.loading = false
					this.setBodyScrollHeight()
					return
				}
				return getGoodsList(params, { refresh: this.isEducationTab }).then(res => {
					if (requestId !== this.contentRequestId) return
					const now = new Date()
					this.goodsList = (res.data || []).filter(isVisibleCatalogGoods).filter(item => {
						if (!this.isEducationTab) return true
						const ended = item.goodsType === 'education' &&
							getCourseSignupPhase(item.educationExt || {}, now) === 'closed'
						return ended === endedCourses
					}).map(this.buildGoodsListItem)
				}).catch(err => {
					if (requestId !== this.contentRequestId) return
					console.log('getGoodsList', err)
					this.contentError = this.isListEmpty ? '加载失败，请检查网络后重试' : '刷新失败，当前显示上次内容'
				}).finally(() => {
					if (requestId !== this.contentRequestId) return
					this.loading = false
					this.setBodyScrollHeight()
				})
			},
			getActivityListFn() {
				const requestId = ++this.contentRequestId
				this.loading = true
				this.contentError = ''
				const params = {
					status: 1
				}
				const isEnded = this.goodsCatrgorySelect === 'ended'
				if (isEnded) {
					params.signFilter = 'ended'
				} else {
					params.signFilter = 'active'
					if (this.goodsCatrgorySelect && this.goodsCatrgorySelect !== 0) {
						params.categoryId = this.goodsCatrgorySelect
					}
				}
				const keyword = String(this.searchKeyword || '').trim()
				if (keyword) {
					params.activityName = keyword
				}
				return getActivityList(params, { refresh: true })
					.then(res => {
						if (requestId !== this.contentRequestId) return
						this.activityList = res.rows || []
					}).catch(err => {
						if (requestId !== this.contentRequestId) return
						console.log('getActivityList', err)
						this.contentError = this.isListEmpty ? '加载失败，请检查网络后重试' : '刷新失败，当前显示上次内容'
					}).finally(() => {
						if (requestId !== this.contentRequestId) return
						this.loading = false
						this.setBodyScrollHeight()
					})
			},
			menuFn(data) {
				this.visibleCardCount = 12
				this.searchKeyword = ''
				this.goodsCatrgorySelect = data.categoryId
				this.goodsList = []
				this.activityList = []
				this.loadContentList()
				this.$nextTick(() => {
					this.setBodyScrollHeight()
				})
			},
			goodsFn(data) {
				if (data.goodsType == 'hotel') {
					uni.navigateTo({
						url: `/packagesMall/GoodsDetails/SojournGoodsDetails?id=${data.goodsId}`
					})
				} else if (data.goodsType == 'education') {
					uni.navigateTo({
						url: `/packagesMall/GoodsDetails/EducationGoodsDetails?id=${data.goodsId}`
					})
				} else {
					uni.navigateTo({
						url: `/packagesMall/GoodsDetails/GoodsDetails?id=${data.goodsId}`
					})
				}
			},
			isActivityFree(item) {
				if (!item) return true
				const isFree = item.isFree
				return isFree === 1 || isFree === '1' || isFree === null || isFree === undefined
			},
			getActivityPrice(item) {
				if (this.isActivityFree(item)) return 0
				return item.vipPrice || item.price || 0
			},
			activityDetailFn(item) {
				uni.navigateTo({
					url: `/packagesMall/Activity/detail/index?id=${item.activityId}`
				})
			}
		}
	}
</script>

<style scoped lang="scss">
	@import 'classify.scss';
</style>
