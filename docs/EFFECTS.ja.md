# FAULT POINTと操作値

[English](EFFECTS.md) · [ガイド](README.ja.md)

同じ壊れた系の個性を保ち、その中で起こる一瞬の事故を撮ります。CLEANはFAULTが選択されていない状態です。選んだ順序にかかわらず、信号の因果順で適用します。

| FAULT POINT | FAULT | 操作値 |
|---|---|---|
| SENSOR | PIXEL DAMAGE | 密度、暗点〜輝点、列の故障 |
| SENSOR | EXPOSURE | 露光欠落、位相速度、帯 |
| READOUT | ROW ERROR | ずれ、帯、欠落、取得済みサンプルの再利用 |
| DATA | BIT ERROR | 活動量、bit位置、burst領域 |
| DATA | ADDRESS ERROR | byte offset、領域、活動量 |
| CFA / RECONSTRUCTION | CFA ERROR | 範囲、位相、領域 |
| CFA / RECONSTRUCTION | DEMOSAIC ERROR | 誤った近傍からの補間、サンプリング |
| COLOR | CHROMA ERROR | 色差のずれ、サンプリング、方向 |
| COLOR | COLOR MAP | パレット位相、周期、混合 |
| CODEC / STREAM | BLOCK ERROR | 量子化の欠落、ブロックサイズ、誤読事故 |
| CODEC / STREAM | STREAM ERROR | デジタル伝送：欠落・再利用・DATAMOSH・FEEDBACK・LINE DECAY。アナログFPV：干渉・色ノイズ・同期の揺れ |
| MEDIA | VHS | 帯域特性、トラッキング、欠落、ノイズ、TAPE DAMAGE（傷・色抜け・下端の乱れ） |
| DISPLAY | CRT | 走査・蛍光体の特性、convergence・syncの故障 |

LEVELは各FAULT固有の密度・距離・露光・事故の影響などへ変換する操作値です。全FAULT共通の物理的なstrengthではありません。内部パラメータの項目数は自由です。

IDENTITYは故障位置やbias、MOTIONは連続的なdriftや位相、EVENTは一時的な事故です。時間が進んでもChainと個体seedを変えません。「ランダムチェーン」は現在の形式で使える効果を2〜5個選び、操作値と全体LEVELを生成します。長押しでRESEEDになります。RESEEDは選択中の故障個体だけを変更し、操作値は保持します。COLOR MAPは個体seedを使いません。リセットは操作値だけを初期化します。

画像の起点は実カメラ、STUDIOの写真、実験機能TAPで選択した素材です。被写体を意味推論で生成・補完しません。RGBのCFA／DEMOSAICは再モザイクによる近似です。CHROMA ERRORは輝度・色差を分けて扱います。BLOCK／STREAMは復号画像の故障モデルで、実bitstream／packetは破壊しません。デジタル伝送の欠落補間は同じフレームのサンプルを使います。DATAMOSHはブロック中央の色変化に応じて前の映像をずらします。FEEDBACKは少しずつ拡大・回転し、色ずれを加えます。LINE DECAYは水平の帯ごとに前の映像を残します。

3つの効果は、媒体・表示処理に入る前の画像を長辺768px以内でGPU上に1枚だけ保持します。最初のフレームには残像がありません。入力元・STREAMのSEED・解像度が変わったとき、時刻が逆行したとき、映像の間隔が2秒を超えたときに履歴をリセットします。FPVに切り替えるか3項目をすべてオフにすると、次の描画時に画像を解放します。NETWORKの映像停止中は履歴の更新も止まります。

VHS／CRTの媒体・表示特性と、その内部の故障は別項目です。TERMINALはCRTの緑色蛍光体profileに統合しました。RAWを唯一の正解とは扱いません。各経路は異なる信号表現です。

STREAM ERRORは静止画・動画共通です。加工RAWに適用できるのはPIXEL DAMAGE〜CFA ERRORの6種類で、RGBプレビューとは別露光・別表現です。[記録形式](FORMATS.ja.md) · [LIVE FAULT](LIVE_FAULT.ja.md)

今のFAULTがどう変化するかはLIVEで設定します。周期・更新間隔は秒単位です。[時間変化の操作](LIVE_FAULT.ja.md)。内部値を直接固定するには、設定で [ADVANCED MODE](ADVANCED_MODE.ja.md) を一括ONにします。

実験的な端末連動がONなら、加工RAWでもブレ・熱雑音・スミアを追加できます。対応範囲と近似の制限は[実験機能](EXPERIMENTAL_SIGNALS.ja.md)を参照してください。


## MEDIAとDISPLAYのモデル

MEDIAではVHS、DVD、Digital thru、Analog thruを選択します。VHS／DVDは途中画像をメディア相当（最大320 × 480／720 × 480）に落とすオプションを持ちます。Analog thruは必ずComposite（320 × 480）またはComponent（720 × 480）相当の途中画像を用い、反射・同期ずれ、接触不良、干渉、色信号の混入を表現します。小さい入力はMEDIA段で拡大しません。数値は帯域の表現用近似で、特定機器の厳密な仕様ではありません。出力の縦横比を保ちます。DVDでは復号後のブロック破損と欠落を表現し、Digital thruはこの段を無加工で通します。

DISPLAYではCRT、Digital thru、Network display、LED displayを選択します。アナログMEDIAの後のDigital thruはピクセル保持または線形補間でアップコンバートします。Networkは実際の更新回数と途中解像度を下げ、次の受信まで画像を保持します。ノイズは重ねません。停止機会（OFFまたは2〜30 FAULT秒ごと）、停止区間（0.1〜1.5 FAULT秒）、更新目標（1〜30 fpsまたは入力と同じ）、解像度（縦横それぞれ20〜100%）を設定します。初期FAULT 0.55では、既定の適用値は12 fps・縦横78%・5秒ごとの機会・0.7秒の停止区間・55%の確率です。現在の適用目標を画面に表示します。自動停止にはLIVEが必要で、停止区間はLIVEの速度に従います。受信には独立した単調な時計を使い、ECHOの古い画像時刻では停止を解除しません。履歴・SEED・互換性は[時間モデル2](TIME_MODEL.ja.md)を参照してください。LEDは素子間隔、正方形のモジュール故障、明示的な更新周波数によるモジュール単位のちらつきを表現します。実際の通信やパケット改変は行いません。すべてRGB用で、処理済みRAWでは迂回します。保存画像の寸法は選択中の撮影形式に従います。

## アナログFPVの色ノイズを調整する

チェーン編集で **STREAM ERROR → 伝送モデル → アナログFPV** を選びます。MEDIA・DISPLAYより前に、受信映像のような色ノイズ・干渉・水平同期の揺れを加えます。

「受信品質」を上げると映像がクリアになります。「干渉の強さ」「干渉帯の幅」「色ノイズ」「色ノイズの大きさ」「同期の揺れ」で、乱れ方を調整できます。大きな色の塊を動かすには「色ノイズの大きさ」を上げます。0%では細かい色ノイズになります。受信品質100%・干渉0%で効果を外せます。モデルを切り替えても各モデルの操作値は保持します。

LIVE OFFでもノイズは動きます。動きを止めるにはLIVEをONにして一時停止、速さを変えるにはLIVEの調整画面を使います。[LIVEの操作](LIVE_FAULT.ja.md)。撮影画面・JPG・通常動画で使えるRGB上の効果で、RAW画素には適用しません。
