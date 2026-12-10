import os
import matplotlib.pyplot as plt
import matplotlib.patches as patches

# Ensure report directory exists
os.makedirs("report", exist_ok=True)

def generate_flowchart():
    # Academic publication dimensions (clean portrait 11 x 15.6 inches)
    fig, ax = plt.subplots(figsize=(11, 15.6), dpi=300)
    ax.set_xlim(0, 11)
    ax.set_ylim(0, 15.6)
    ax.axis('off')

    # Color Palette - IEEE / ACM Academic Style
    MED_BLUE   = '#1E4E79'  # Secondary borders & titles
    BORDER_CLR = '#2B4C7E'  # Crisp dark-blue borders
    ACCENT_YES = '#1B7A43'  # Green for positive decision paths
    ACCENT_NO  = '#B83232'  # Red for reject/freeze paths
    TXT_DARK   = '#1A202C'  # Primary text
    TXT_MUTED  = '#4A5568'  # Subtitle/spec text

    def draw_subsystem_container(x, y, w, h, title):
        """Draws an architectural subsystem container with dashed border and clean title pill."""
        rect = patches.Rectangle((x, y), w, h,
                                 linewidth=1.2, edgecolor='#A0AEC0',
                                 facecolor='#FAFCFE', linestyle='--', zorder=1)
        ax.add_patch(rect)
        
        # Crisp solid pill badge for the title so it never clashes with lines
        title_w = len(title) * 0.115 + 0.5
        pill = patches.FancyBboxPatch((x + 0.2, y + h - 0.18), title_w, 0.36,
                                     boxstyle="round,pad=0.04",
                                     ec='#CBD5E0', fc='#EDF2F7', lw=1.0, zorder=2)
        ax.add_patch(pill)
        ax.text(x + 0.2 + title_w / 2.0, y + h, title.upper(),
                fontsize=7.8, fontweight='bold', color='#2D3748', ha='center', va='center', zorder=3)

    def draw_component(x, y, w, h, title, subtitle="", header_color=MED_BLUE, zorder=4):
        """Draws a professional software architecture block with a colored header strip."""
        rect = patches.FancyBboxPatch((x, y), w, h,
                                     boxstyle="square,pad=0.0",
                                     ec=BORDER_CLR, fc='#FFFFFF', lw=1.4, zorder=zorder)
        ax.add_patch(rect)
        
        # Header banner strip
        h_strip = 0.32
        header_rect = patches.Rectangle((x, y + h - h_strip), w, h_strip,
                                        facecolor=header_color, edgecolor=BORDER_CLR, lw=1.4, zorder=zorder+1)
        ax.add_patch(header_rect)
        
        cx = x + w / 2.0
        ax.text(cx, y + h - (h_strip / 2.0), title,
                ha='center', va='center', fontsize=9.2, fontweight='bold', color='#FFFFFF', zorder=zorder+2)
        
        if subtitle:
            ax.text(cx, y + (h - h_strip) / 2.0, subtitle,
                    ha='center', va='center', fontsize=8.0, color=TXT_DARK, zorder=zorder+2)

    def draw_diamond(cx, cy, w, h, title, subtitle="", zorder=4):
        """Draws an IEEE standard decision diamond."""
        pts = [[cx, cy + h/2.0], [cx + w/2.0, cy], [cx, cy - h/2.0], [cx - w/2.0, cy]]
        poly = patches.Polygon(pts, closed=True, edgecolor='#C05621',
                               facecolor='#FFFAF0', lw=1.5, zorder=zorder)
        ax.add_patch(poly)
        ax.text(cx, cy + 0.10, title, ha='center', va='center',
                fontsize=9.0, fontweight='bold', color='#7B341E', zorder=zorder+1)
        if subtitle:
            ax.text(cx, cy - 0.15, subtitle, ha='center', va='center',
                    fontsize=7.3, color='#9C4221', zorder=zorder+1)

    def draw_arrow(x1, y1, x2, y2, label="", label_pos=(0, 0), label_color=TXT_DARK, zorder=2):
        """Draws crisp straight arrows."""
        ax.annotate('', xy=(x2, y2), xytext=(x1, y1),
                    arrowprops=dict(arrowstyle="-|>", lw=1.6, color="#2D3748",
                                    mutation_scale=11, shrinkA=0, shrinkB=0),
                    zorder=zorder)
        if label:
            lx = (x1 + x2)/2.0 + label_pos[0]
            ly = (y1 + y2)/2.0 + label_pos[1]
            ax.text(lx, ly, label, fontsize=8.2, fontweight='bold', color=label_color,
                    ha='center', va='center', zorder=zorder+1)

    def draw_elbow_arrow(pts, label="", label_pos=(0, 0), label_color=TXT_DARK, zorder=2):
        """Draws orthogonal 90-degree elbow arrows for clean Manhattan routing."""
        for i in range(len(pts) - 1):
            p1 = pts[i]
            p2 = pts[i+1]
            if i == len(pts) - 2:
                ax.annotate('', xy=(p2[0], p2[1]), xytext=(p1[0], p1[1]),
                            arrowprops=dict(arrowstyle="-|>", lw=1.6, color="#2D3748",
                                            mutation_scale=11, shrinkA=0, shrinkB=0),
                            zorder=zorder)
            else:
                ax.plot([p1[0], p2[0]], [p1[1], p2[1]], color="#2D3748", lw=1.6, zorder=zorder)
        
        if label and len(pts) >= 2:
            ax.text(label_pos[0], label_pos[1], label, fontsize=8.2,
                    fontweight='bold', color=label_color, ha='center', va='center', zorder=zorder+1)

    # -------------------------------------------------------------------------
    # STAGE 1: PERCEPTION & ZERO-TRUST AUTHENTICATION
    # -------------------------------------------------------------------------
    draw_subsystem_container(0.6, 9.8, 9.8, 5.4, "Stage 1: Perception & Zero-Trust Subsystem")

    # 1. Camera Input
    draw_component(3.6, 14.15, 3.8, 0.75, "1. Video Capture (Webcam)",
                   "720p HD @ 30 FPS Stream\nOpenCV DirectShow API")

    # Arrow 1 -> 2
    draw_arrow(5.5, 14.15, 5.5, 13.5, label="Raw RGB Frames", label_pos=(0.95, 0.0), label_color=TXT_MUTED)

    # 2. Pose & Metric Distance
    draw_component(2.5, 12.6, 6.0, 0.9, "2. Person Detection & Distance Estimation",
                   "YOLOv8n-Pose (17 Joints) + ByteTrack Tracker\nPinhole Perspective Metric Distance Model: Z = (F · W_body) / W_px")

    # Arrow 2 -> 3
    draw_arrow(5.5, 12.6, 5.5, 11.9, label="Body Bounding Box + Distance (m)", label_pos=(1.6, 0.0), label_color=TXT_MUTED)

    # 3. Decision: Zero-Trust Teacher Authenticated?
    draw_diamond(5.5, 11.25, 3.8, 1.25, "Zero-Trust Match?", "SFace Cosine >= 0.363\nTorso HSV Hist Corr >= 0.70")

    # Reject Branch (Orthogonal to right)
    draw_elbow_arrow([(7.4, 11.25), (9.3, 11.25), (9.3, 10.6)],
                     label="NO: Bystander", label_pos=(8.45, 11.45), label_color=ACCENT_NO)

    # Reject Block
    rect_rej = patches.FancyBboxPatch((8.2, 9.75), 2.2, 0.85,
                                      boxstyle="round,pad=0.08",
                                      ec='#E53E3E', fc='#FFF5F5', lw=1.4, zorder=4)
    ax.add_patch(rect_rej)
    ax.text(9.3, 10.25, "REJECT & FREEZE", ha='center', va='center',
            fontsize=8.5, fontweight='bold', color='#C53030', zorder=5)
    ax.text(9.3, 9.95, "Ignore Student Gestures", ha='center', va='center',
            fontsize=7.2, color='#742A2A', zorder=5)

    # Accept Path (Straight down)
    draw_arrow(5.5, 10.625, 5.5, 9.95, label="YES: Enrolled Teacher", label_pos=(1.25, 0.0), label_color=ACCENT_YES)

    # -------------------------------------------------------------------------
    # STAGE 2: DUAL-MODE TRACKING PIPELINES
    # -------------------------------------------------------------------------
    draw_subsystem_container(0.6, 4.3, 9.8, 5.25, "Stage 2: Dual-Mode Tracking Pipelines")

    # Mode Decision Diamond (Y center at 8.75, nicely within container)
    draw_diamond(5.5, 8.75, 3.4, 1.05, "Distance < 3.5m?", "Adaptive Routing Gate")

    # Near Mode Branch (Left: < 3.5m)
    draw_elbow_arrow([(3.8, 8.75), (2.75, 8.75), (2.75, 8.0)],
                     label="YES (Near Mode)", label_pos=(2.75, 9.0), label_color=ACCENT_YES)

    # Far Mode Branch (Right: >= 3.5m)
    draw_elbow_arrow([(7.2, 8.75), (8.25, 8.75), (8.25, 8.0)],
                     label="NO (Far Mode)", label_pos=(8.25, 9.0), label_color='#C05621')

    # NEAR MODE COLUMN
    draw_component(0.8, 7.15, 3.9, 0.85, "Near: Index Fingertip Tracking",
                   "MediaPipe Hands: Direct Landmark #8\nEliminates knuckle-offset dropouts", header_color='#1E4E79')

    draw_arrow(2.75, 7.15, 2.75, 6.55)

    draw_component(0.8, 5.7, 3.9, 0.85, "Near: Adaptive Interaction Box",
                   "Dynamic mapping zone (Y: 0.28 to 0.68)\nGuarantees 100% reach to top taskbar & corners", header_color='#1E4E79')

    draw_arrow(2.75, 5.7, 2.75, 5.1)

    draw_component(0.8, 4.25, 3.9, 0.85, "Near: 1€ Filter & Click Anchor",
                   "1€ Adaptive Smoothing (< 0.8px jitter)\nAnti-Slip Anchor: Freezes (X,Y) on pinch", header_color='#1E4E79')

    # FAR MODE COLUMN
    draw_component(6.3, 7.15, 3.9, 0.85, "Far: Raised Wrist Pose Tracking",
                   "YOLOv8n-Pose: Tracks arm skeleton\nOperational up to 10.0m lecture range", header_color='#2C5282')

    draw_arrow(8.25, 7.15, 8.25, 6.55)

    draw_component(6.3, 5.7, 3.9, 0.85, "Far: Relative Displacement Scaler",
                   "Calculates vector displacement (ΔX, ΔY)\nAdaptive 2.8x velocity gain multiplier", header_color='#2C5282')

    draw_arrow(8.25, 5.7, 8.25, 5.1)

    draw_component(6.3, 4.25, 3.9, 0.85, "Far: 1.0-Second Dwell Click Engine",
                   "Stationary hold within 25px radius\nAuto left-click with circular progress cue", header_color='#2C5282')

    # -------------------------------------------------------------------------
    # STAGE 3: OS DISPATCH & MULTIMODAL VOICE INTERFACE
    # -------------------------------------------------------------------------
    draw_subsystem_container(0.6, 0.35, 9.8, 3.25, "Stage 3: OS Dispatch & Voice")

    # Clean convergence: Both pipelines merge at horizontal bus (y = 3.75) into a single center arrow (x = 5.5)
    # The arrow is at x = 5.5, while the Stage 3 pill ends at x = 4.6 (generous 0.9 clearance)
    ax.plot([2.75, 2.75, 8.25, 8.25], [4.25, 3.75, 3.75, 4.25], color="#2D3748", lw=1.6, zorder=2)
    draw_arrow(5.5, 3.75, 5.5, 2.9, label="Normalized Screen Coordinates (X, Y)",
               label_pos=(1.8, 0.0), label_color=TXT_MUTED)

    # OS Mouse Dispatcher (Top at 2.90, Bottom at 2.15)
    draw_component(2.5, 2.15, 6.0, 0.75, "4. Operating System Mouse Dispatcher",
                   "Native Win32 API (user32.dll): SetCursorPos() & mouse_event()\nZero-latency sub-pixel screen mapping",
                   header_color='#2B6CB0')

    # Voice Automation Subsystem Box (uses clean text without missing font glyphs)
    draw_component(0.8, 0.55, 9.4, 1.25, "5. Multimodal Voice Automation Engine (Parallel Thread)",
                   "Spoken Direct Commands: Launch/Close Apps (Notepad, Chrome), Browser Tabs, Google Search, Clipboard Dictation\n"
                   "Voice-Only Mode (Pause Hand Mouse): Toggle via Floating Pill [Pause], Tray Icon, F8 Hotkey, or 'Pause Mouse' phrase\n"
                   "Effect: Completely freezes gesture mouse while keeping speech commands 100% active during lecturing",
                   header_color='#553C9A')

    # Link from Voice Mode to OS Dispatcher
    draw_arrow(5.5, 1.80, 5.5, 2.15, label="Voice Control & State Gate", label_pos=(1.5, 0.0), label_color='#553C9A')

    plt.tight_layout()
    plt.savefig("report/flowchart.png", dpi=300, bbox_inches='tight')
    plt.close()
    print("Generated publication-grade report/flowchart.png successfully!")

def generate_security_fsm():
    fig, ax = plt.subplots(figsize=(11, 6.5), dpi=300)
    ax.set_xlim(0, 11)
    ax.set_ylim(0, 6.5)
    ax.axis('off')

    def draw_state(x, y, w, h, title, sub, fill, border):
        shadow = patches.FancyBboxPatch((x + 0.06, y - 0.06), w, h,
                                       boxstyle="round,pad=0.18",
                                       ec="none", fc="#E2E8F0")
        ax.add_patch(shadow)
        rect = patches.FancyBboxPatch((x, y), w, h,
                                     boxstyle="round,pad=0.18",
                                     ec=border, fc=fill, lw=2.0)
        ax.add_patch(rect)
        cx, cy = x + w / 2.0, y + h / 2.0
        ax.text(cx, cy + 0.18, title, ha='center', va='center', fontsize=11.5, fontweight='bold', color='#1A202C')
        ax.text(cx, cy - 0.20, sub, ha='center', va='center', fontsize=9.0, color='#4A5568')

    # States with generous 3.0 horizontal gap and 2.1 vertical gap
    # Left column: x=0.8 to x=4.0
    # Right column: x=7.0 to x=10.2
    draw_state(0.8, 4.3, 3.2, 1.3, "1. IDLE / SAFE", "Mouse Frozen (No teacher)", "#EDF2F7", "#718096")
    draw_state(7.0, 4.3, 3.2, 1.3, "2. ENROLLING", "PIN Verified + 5s Face Scan", "#FEFCBF", "#D69E2E")
    draw_state(7.0, 0.9, 3.2, 1.3, "3. LOCKED (Active)", "Teacher Gestures Active", "#C6F6D5", "#276749")
    draw_state(0.8, 0.9, 3.2, 1.3, "4. LOST / FROZEN", "Safety Lock: Student Blocked", "#FED7D7", "#E53E3E")

    def arrow(x1, y1, x2, y2):
        ax.annotate('', xy=(x2, y2), xytext=(x1, y1),
                    arrowprops=dict(arrowstyle="->", lw=2.2, color="#2D3748", shrinkA=8, shrinkB=8))

    # 1 -> 2 (Top horizontal forward)
    arrow(4.0, 4.95, 7.0, 4.95)
    ax.text(5.5, 5.25, "Master PIN\nVerified", fontsize=10, fontweight='bold', color="#2B6CB0", ha='center', va='bottom')

    # 2 -> 3 (Right vertical downward)
    arrow(8.6, 4.3, 8.6, 2.2)
    ax.text(8.9, 3.25, "Enrollment Complete\n(SFace + Clothes)", fontsize=9.5, fontweight='bold', color="#276749", ha='left', va='center')

    # 3 -> 4 (Bottom horizontal: teacher lost/occluded)
    arrow(7.0, 1.15, 4.0, 1.15)
    ax.text(5.5, 0.75, "Teacher Missing > 1.5s\n(Safety Lockout)", fontsize=9.5, fontweight='bold', color="#C53030", ha='center', va='top')

    # 4 -> 3 (Bottom horizontal return: teacher returns)
    arrow(4.0, 1.95, 7.0, 1.95)
    ax.text(5.5, 2.30, "Teacher Returns\n(Re-Identified)", fontsize=9.5, fontweight='bold', color="#2F855A", ha='center', va='bottom')

    # 4 -> 1 (Left vertical upward: timeout to idle)
    arrow(2.4, 2.2, 2.4, 4.3)
    ax.text(2.1, 3.25, "Session Timeout\n(> 30s away)", fontsize=9.5, fontweight='bold', color="#718096", ha='right', va='center')

    plt.tight_layout()
    plt.savefig("report/security_fsm.png", dpi=300, bbox_inches='tight')
    plt.close()
    print("Generated report/security_fsm.png successfully!")

generate_flowchart()
generate_security_fsm()
