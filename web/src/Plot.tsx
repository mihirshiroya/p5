import { useEffect, useRef } from 'react'
import { init, use, graphic } from 'echarts/core'
import { GridComponent, TooltipComponent, LegendComponent, AriaComponent } from 'echarts/components'
import { LineChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'
use([GridComponent, TooltipComponent, LegendComponent, AriaComponent, LineChart, CanvasRenderer])

type Series = { label:string; points:number[][]; color:string; dashed?:boolean }
export default function Plot({ series, unit }: {series: Series[]; unit: string}) {
  const el = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const chart = init(el.current!)
    const observer = new ResizeObserver(() => chart.resize())
    observer.observe(el.current!)
    chart.setOption({
      aria: {enabled: true},
      animation:false,
      textStyle:{fontFamily:'Inter Variable, sans-serif'},
      legend: {left:0,top:0,itemWidth:14,itemHeight:8,textStyle:{color:'#566178'}},
      grid: {top:56,bottom:28,left:48,right:18},
      tooltip: {trigger:'axis', confine:true, valueFormatter:(v:number) => v.toLocaleString() + ' ' + unit},
      xAxis:{type:'time',splitNumber:5,axisLine:{show:false},axisTick:{show:false},axisLabel:{color:'#657086',hideOverlap:true}},
      yAxis:{type:'value',min:0,splitNumber:5,axisLabel:{color:'#657086'},splitLine:{lineStyle:{color:'#e3e6f0',type:'dashed'}}},
      series:series.map(({label,points,color,dashed},i) => ({
        name:label, data:points, type:'line',showSymbol:false, smooth:0.15, color,
        lineStyle:{width:2.4,type:dashed?'dashed':'solid'},
        areaStyle:i===0 ? {color:new graphic.LinearGradient(0,0,0,1,[{offset:0,color:color+'46'},{offset:1,color:color+'02'}])}:undefined
      }))
    })
    return () => { observer.disconnect(); chart.dispose() }
  },[series,unit])
  return <div ref={el} style={{height:300}} />
}
