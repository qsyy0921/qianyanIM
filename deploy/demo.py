"""Open a local, masked viewer for the three test accounts. No clipboard or shell output."""
import tkinter as tk
from tkinter import ttk
from database import CREDENTIALS, accounts

if __name__=="__main__":
    if not CREDENTIALS.exists():
        raise SystemExit("Missing demo credentials for this Windows account")
    root=tk.Tk()
    root.title("千言 · 本机演示账号")
    root.resizable(False,False)
    ttk.Label(root,text="按住查看密码，松开隐藏。请使用独立浏览器窗口。").grid(
        row=0,column=0,columnspan=3,padx=16,pady=12)
    for row,(user,password) in enumerate(accounts().items(),1):
        ttk.Label(root,text=user).grid(row=row,column=0,padx=12,pady=10)
        box=ttk.Entry(root,width=30,show="•",exportselection=False)
        box.insert(0,password)
        box.configure(state="readonly")
        box.grid(row=row,column=1)
        button=ttk.Button(root,text="按住查看")
        button.grid(row=row,column=2,padx=12)
        button.bind("<ButtonPress-1>",lambda _,b=box:b.configure(show=""))
        for event in ("<ButtonRelease-1>","<Leave>","<FocusOut>"):
            button.bind(event,lambda _,b=box:b.configure(show="•"))
    root.after(120000,root.destroy)
    root.mainloop()
