<script lang="ts">
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { feature } from 'topojson-client'
import type { Topology, GeometryCollection } from 'topojson-specification'
import land from 'world-atlas/land-50m.json?raw'

// Decode once in this lazy chunk. No remote tiles or coordinates leave the browser.
const atlas: Topology<{ land: GeometryCollection }> = JSON.parse(land)
const coast = feature(atlas, atlas.objects.land)
</script>

<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, watch } from 'vue'
import type { Stop } from '@/utils/travel'

const props = defineProps<{ stops: Stop[]; active: number }>()
const emit = defineEmits<{ select: [index: number] }>()
const host = ref<HTMLDivElement>()
let map: L.Map
let observer: ResizeObserver
let markers: L.LayerGroup
const pins: L.Marker[] = []
let highlighted: L.Marker | undefined
let progress: L.Polyline
let spotlight: L.CircleMarker
const worlds = new Map<number, L.LayerGroup>()

function paintCoast() {
  const bounds = map.getBounds()
  const first = Math.floor((bounds.getWest() + 180) / 360)
  const last = Math.floor((bounds.getEast() + 180) / 360)
  for (const [world, layer] of worlds) {
    if (world < first || world > last) {
      layer.remove()
      worlds.delete(world)
    }
  }
  for (let world = first; world <= last; world++) {
    if (worlds.has(world)) continue
    const shift = world * 360
    const base = L.layerGroup().addTo(map)
    worlds.set(world, base)
    L.geoJSON(coast, {
      coordsToLatLng: ([x, y]) => L.latLng(y, x + shift),
      interactive: false, pane: 'earth', style: {
        color: '#4f728a', weight: 0.9, fillColor: '#1e394f', fillOpacity: 1,
      },
    }).addTo(base)
    const grid: L.LatLngTuple[][] = []
    for (let x = -180; x < 180; x += 15) grid.push([[-90, x + shift], [90, x + shift]])
    for (let y = -75; y < 90; y += 15) grid.push([[y, shift - 180], [y, shift + 180]])
    L.polyline(grid, { pane: 'earth', interactive: false, color: '#9bbacc', opacity: 0.12, weight: 1 }).addTo(base)
  }
}

function overview() {
  if (!props.stops.length) {
    map.fitBounds([[-75, -180], [85, 180]], { animate: false })
    return
  }
  map.fitBounds(props.stops.map((stop) => stop.position), {
    animate: false, padding: [42, 50], maxZoom: props.stops.length > 1 ? 12 : 5,
  })
}

function highlight() {
  const stop = props.stops[props.active]
  if (!stop) return
  highlighted?.setZIndexOffset(0)
  highlighted?.getElement()?.removeAttribute('aria-current')
  highlighted = pins[props.active]
  highlighted.setZIndexOffset(1000)
  highlighted.getElement()?.setAttribute('aria-current', 'step')
  spotlight.setLatLng(stop.position).bringToFront()
  progress.setLatLngs(props.stops.slice(0, props.active + 1).map((item) => item.position))
  map.panInside(stop.position, { padding: [42, 48], animate: false })
}

function redraw() {
  markers.clearLayers()
  pins.length = 0
  highlighted = undefined
  overview()
  if (!props.stops.length) return
  const path = props.stops.map((stop) => stop.position)
  L.polyline(path, { interactive: false, weight: 2, color: '#f6db98', opacity: .72, dashArray: '5 7' }).addTo(markers)
  progress = L.polyline([], { interactive: false, color: '#ffdb92', weight: 3 }).addTo(markers)
  spotlight = L.circleMarker(path[0], {
    interactive: false, radius: 16, weight: 2, color: '#ffda8b', fillOpacity: .25,
  }).addTo(markers)
  props.stops.forEach(({ position, memory }, index) => {
    const label = document.createElement('span')
    label.textContent = memory.locationName || memory.title
    const marker = L.marker(position, {
      title: label.textContent, icon: L.divIcon({
        className: 'trip-pin', html: String(index + 1), iconSize: [24, 24],
      }),
    }).addTo(markers)
    pins.push(marker)
    marker.bindTooltip(label, { direction: 'top', offset: [0, -12] })
    marker.on('click', () => emit('select', index))
  })
  highlight()
}

onMounted(() => {
  map = L.map(host.value!, {
    crs: L.CRS.EPSG4326, minZoom: -1, maxZoom: 15, zoomSnap: .25, zoomDelta: 1,
    zoomControl: false, attributionControl: false, zoomAnimation: false, fadeAnimation: false,
  })
  map.createPane('earth').style.zIndex = '250'
  L.control.zoom({ zoomInTitle: '放大', zoomOutTitle: '缩小' }).addTo(map)
  L.control.scale({ imperial: false, maxWidth: 90 }).addTo(map)
  map.on('moveend', paintCoast)
  markers = L.layerGroup().addTo(map)
  redraw()
  observer = new ResizeObserver(() => {
    map.invalidateSize({ animate: false })
    overview()
  })
  observer.observe(host.value!)
})
watch(() => props.stops, redraw)
watch(() => props.active, highlight)
onBeforeUnmount(() => {
  observer?.disconnect()
  map?.remove()
  worlds.clear()
})
</script>

<template>
  <div class="chart">
    <div ref="host" class="earth" aria-label="旅行轨迹地图" />
    <button type="button" class="fit" @click="overview">全览</button>
    <span class="source">Natural Earth</span>
  </div>
</template>

<style scoped>
.chart { isolation: isolate; position: relative; height: 100%; overflow: hidden; border-radius: 16px; }
.earth { height: 100%; background: radial-gradient(ellipse at 60% 40%, #102039, #080f20); }
.fit, .source { position: absolute; z-index: 1000; right: 10px; }
.fit { top: 10px; background: #101c2f; border: 1px solid #506377; border-radius: 9px; padding: 8px 13px; color: #dde5ed; cursor: pointer; }
.source { bottom: 6px; font: 10px system-ui; color: #abc1d2; pointer-events: none; }
.earth :deep(.trip-pin) { display: grid; place-items: center; background: #ffe0a4; color: #33230d; border-radius: 50%; font: 600 11px system-ui; box-shadow: 0 0 0 2px #563e23, 0 0 16px #ffc8666b; }
.earth :deep(.trip-pin[aria-current]) { background: #fff8e7; box-shadow: 0 0 0 3px #b98a40, 0 0 24px #ffbe55; }
.earth :deep(.leaflet-tooltip) { max-width: 200px; white-space: normal; overflow-wrap: anywhere; }
.earth :deep(.leaflet-control-zoom a) { background: #101c2f; color: #d7e4eb; border-color: #334357; }
.earth :deep(.leaflet-control-scale-line) { background: #0d172988; color: #bcd2df; text-shadow: none; border-color: #8ca9be; }
</style>
