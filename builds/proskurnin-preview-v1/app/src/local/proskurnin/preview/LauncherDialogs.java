package local.proskurnin.preview;
import android.app.*;import android.content.*;import android.graphics.Typeface;import android.graphics.drawable.*;import android.view.*;import android.widget.*;
/** Launcher-owned dialogs only. Native controls retain DPAD, Back and accessibility semantics. */
final class LauncherDialogs {
 static int dp(Context c,int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
 static GradientDrawable shape(Context c,int fill,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(c,radius));if(stroke!=0)d.setStroke(dp(c,1),stroke);return d;}
 static StateListDrawable focus(Context c){StateListDrawable d=new StateListDrawable();int[][] states={{android.R.attr.state_pressed},{android.R.attr.state_focused},{android.R.attr.state_selected}};for(int[] state:states)d.addState(state,shape(c,0xff30465f,0xffbcd8f5,12));d.addState(new int[]{},shape(c,0x00000000,0,12));return d;}
 static class Builder extends AlertDialog.Builder {
  final Context context;
  TextView caption;
  private java.util.function.Supplier<String[]> rows;
  private DialogInterface.OnClickListener pick;
  private ArrayAdapter<CharSequence> itemsAdapter;
  private final java.util.ArrayList<CharSequence> values=new java.util.ArrayList<>();
  Builder(Context c){super(c);context=c;}
  @Override public Builder setCustomTitle(View title){super.setCustomTitle(title);return this;}
  // Only navigation menus persist. A normal picker or confirmation still dismisses once.
  Builder menu(java.util.function.Supplier<String[]> labels,DialogInterface.OnClickListener listener){
   rows=labels;
   pick=listener;
   return setItems(labels.get(),null);
  }
  @Override public Builder setTitle(CharSequence title){TextView t=new TextView(context);caption=t;t.setText(title);t.setTextSize(23);t.setTextColor(0xffedf2f8);t.setTypeface(Typeface.create("sans-serif-medium",0));t.setPadding(dp(context,26),dp(context,22),dp(context,26),dp(context,14));super.setCustomTitle(t);return this;}
  @Override public Builder setItems(CharSequence[] items,DialogInterface.OnClickListener listener){
   values.clear();
   java.util.Collections.addAll(values,items);
   itemsAdapter=new ArrayAdapter<CharSequence>(context,android.R.layout.simple_list_item_1,values){
    public View getView(int position,View old,ViewGroup parent){TextView t=(TextView)super.getView(position,old,parent);t.setTextSize(18);t.setTextColor(0xffe1e8f1);t.setTypeface(Typeface.create("sans-serif",0));t.setGravity(Gravity.CENTER_VERTICAL);t.setMinHeight(dp(context,46));t.setSingleLine(false);t.setPadding(dp(context,18),dp(context,10),dp(context,18),dp(context,10));return t;}
   };super.setAdapter(itemsAdapter,listener);return this;
  }
  private void bindMenu(AlertDialog dialog){
   ListView list=dialog.getListView();
   Runnable update=()->{
    if(!dialog.isShowing())return;
    String[] next=rows.get();
    if(values.equals(java.util.Arrays.asList(next)))return;
    int pos=list.getSelectedItemPosition();
    View selected=list.getSelectedView();
    int top=selected==null?0:selected.getTop()-list.getListPaddingTop();
    values.clear();
    java.util.Collections.addAll(values,next);
    itemsAdapter.notifyDataSetChanged();
    if(pos>=0 && next.length>0 && list.hasFocus())
     list.setSelectionFromTop(Math.min(pos,next.length-1),top);
   };
   list.setOnItemClickListener((parent,view,index,id)->{
    if(!dialog.isShowing() || !list.hasWindowFocus())return;
    pick.onClick(dialog,index);
    update.run();
   });
   View decor=dialog.getWindow().getDecorView();
   decor.setTag(update);
   // A new dialog can start in touch mode even when the preceding click came from OK.
   list.post(()->{
    if(dialog.isShowing() && list.hasWindowFocus() && list.getSelectedItemPosition()<0){
     list.requestFocusFromTouch();
     list.setSelection(0);
    }
   });
   decor.getViewTreeObserver().addOnWindowFocusChangeListener(focused->{
    if(!dialog.isShowing())return;
    // Keep the real ListView and its scroll position under a child dialog.
    decor.setAlpha(focused?1f:0f);
    if(focused)update.run();
   });
  }
  @Override public AlertDialog create(){
   AlertDialog dialog=super.create();
   if(context instanceof MainActivity)((MainActivity)context).homeDialogs.track(dialog);
   dialog.setOnShowListener(d->{
    if(!dialog.isShowing())return;
    decorate(dialog);
    if(rows!=null)bindMenu(dialog);
   });
   return dialog;
  }
 }
 static void refresh(DialogInterface window){
  AlertDialog dialog=(AlertDialog)window;
  if(!dialog.isShowing())return;
  Object action=dialog.getWindow().getDecorView().getTag();
  if(action instanceof Runnable)((Runnable)action).run();
 }
 // Leave room for the native thumb even while it fades in or out.
 static int scrollGutter(View view){
  return view.getScrollBarSize()+dp(view.getContext(),6);
 }
 static void separateScrollbar(ListView list,int side,int top,int bottom){
  // An inside overlay follows the content padding and would still cover the selector.
  list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
  int end=Math.max(side,scrollGutter(list));
  list.setPaddingRelative(side,top,end,bottom);
 }
 static void decorate(AlertDialog d){Context c=d.getContext();Window w=d.getWindow();if(w==null)return;
  w.setBackgroundDrawable(shape(c,0xff182330,0xff394b60,20));WindowManager.LayoutParams a=w.getAttributes();a.dimAmount=.65f;a.width=Math.min(dp(c,520),(int)(c.getResources().getDisplayMetrics().widthPixels*.82));w.setAttributes(a);w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
  TextView message=d.findViewById(android.R.id.message);if(message!=null){message.setTextColor(0xffcbd6e3);message.setTextSize(19);message.setLineSpacing(dp(c,4),1);}
  for(int id:new int[]{DialogInterface.BUTTON_POSITIVE,DialogInterface.BUTTON_NEGATIVE,DialogInterface.BUTTON_NEUTRAL}){Button b=d.getButton(id);if(b!=null){b.setAllCaps(false);b.setTextSize(18);b.setTextColor(0xffdfebf8);b.setBackground(focus(c));b.setPadding(dp(c,20),dp(c,8),dp(c,20),dp(c,8));}}
  ListView list=d.getListView();if(list!=null){list.setDivider(null);separateScrollbar(list,dp(c,12),dp(c,4),dp(c,12));list.setClipToPadding(false);list.setSelector(focus(c));list.setDrawSelectorOnTop(false);list.requestFocusFromTouch();int selected=list.getCheckedItemPosition();list.setSelection(selected>=0?selected:0);}
 }
}
