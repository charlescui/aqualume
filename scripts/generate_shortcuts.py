#!/usr/bin/env python3
"""Regenerates Apple-signed iOS .shortcut files if you ever want to point to a different IP/host."""
import os
import plistlib
import subprocess
import sys
import uuid


def build_and_sign(upload_url: str, out_signed: str):
    repeat_id = str(uuid.uuid4()).upper()
    url_var_id = str(uuid.uuid4()).upper()
    count_id = str(uuid.uuid4()).upper()

    workflow = {
        "WFWorkflowMinimumClientVersionString": "900",
        "WFWorkflowMinimumClientVersion": 900,
        "WFWorkflowClientVersion": "2605.0.5",
        "WFWorkflowIcon": {
            "WFWorkflowIconStartColor": 4274264319,  # Watery Blue / Teal Aqua
            "WFWorkflowIconGlyphNumber": 59761,
        },
        "WFWorkflowHasShortcutInputVariables": True,
        "WFWorkflowImportQuestions": [],
        "WFWorkflowInputContentItemClasses": [
            "WFImageContentItem",
            "WFPhotoMediaContentItem",
            "WFAVAssetContentItem",
            "WFGenericFileContentItem",
        ],
        "WFWorkflowOutputContentItemClasses": [],
        "WFWorkflowTypes": ["ActionExtension", "NCWidget", "QuickActions"],
        "WFWorkflowNoInputBehavior": {
            "Name": "WFWorkflowNoInputBehaviorAskForInput",
            "Parameters": {"ItemClass": "WFPhotoMediaContentItem"},
        },
        "WFWorkflowActions": [
            {
                "WFWorkflowActionIdentifier": "is.workflow.actions.gettext",
                "WFWorkflowActionParameters": {"UUID": url_var_id, "WFTextActionText": upload_url},
            },
            {
                "WFWorkflowActionIdentifier": "is.workflow.actions.count",
                "WFWorkflowActionParameters": {
                    "UUID": count_id,
                    "Input": {"Value": {"Type": "ExtensionInput"}, "WFSerializationType": "WFTextTokenAttachment"},
                    "WFCountType": "Items",
                },
            },
            {
                "WFWorkflowActionIdentifier": "is.workflow.actions.repeat.each",
                "WFWorkflowActionParameters": {
                    "GroupingIdentifier": repeat_id,
                    "WFControlFlowMode": 0,
                    "WFInput": {"Value": {"Type": "ExtensionInput"}, "WFSerializationType": "WFTextTokenAttachment"},
                },
            },
            {
                "WFWorkflowActionIdentifier": "is.workflow.actions.downloadurl",
                "WFWorkflowActionParameters": {
                    "WFURL": {
                        "Value": {
                            "attachmentsByRange": {
                                "{0, 1}": {"OutputName": "文本", "OutputUUID": url_var_id, "Type": "ActionOutput"}
                            },
                            "string": "\ufffc",
                        },
                        "WFSerializationType": "WFTextTokenString",
                    },
                    "WFHTTPMethod": "POST",
                    "WFHTTPBodyType": "File",
                    "WFRequestVariable": {
                        "Value": {"Type": "Variable", "VariableName": "Repeat Item"},
                        "WFSerializationType": "WFTextTokenAttachment",
                    },
                },
            },
            {
                "WFWorkflowActionIdentifier": "is.workflow.actions.repeat.each",
                "WFWorkflowActionParameters": {"GroupingIdentifier": repeat_id, "WFControlFlowMode": 2},
            },
            {
                "WFWorkflowActionIdentifier": "is.workflow.actions.notification",
                "WFWorkflowActionParameters": {
                    "WFNotificationActionTitle": "闺蜜机相册",
                    "WFNotificationActionBody": {
                        "Value": {
                            "attachmentsByRange": {
                                "{4, 1}": {"OutputName": "数量", "OutputUUID": count_id, "Type": "ActionOutput"}
                            },
                            "string": "已发送 \ufffc 项到闺蜜机相册 ✨",
                        },
                        "WFSerializationType": "WFTextTokenString",
                    },
                },
            },
        ],
    }

    tmp_unsigned = os.path.join(os.path.dirname(out_signed), "_unsigned_tmp.shortcut")
    with open(tmp_unsigned, "wb") as f:
        plistlib.dump(workflow, f, fmt=plistlib.FMT_BINARY)
    try:
        subprocess.run(
            ["shortcuts", "sign", "--mode", "anyone", "--input", tmp_unsigned, "--output", out_signed],
            check=True,
        )
    finally:
        if os.path.exists(tmp_unsigned):
            os.remove(tmp_unsigned)


if __name__ == "__main__":
    ip = sys.argv[1] if len(sys.argv) > 1 else "192.168.124.42"
    assets_dir = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "shortcuts")
    os.makedirs(assets_dir, exist_ok=True)
    build_and_sign(f"http://{ip}:8080/api/upload?source=shortcut", os.path.join(assets_dir, "send_to_frame_ip.shortcut"))
    build_and_sign("http://xiangce.local:8080/api/upload?source=shortcut", os.path.join(assets_dir, "send_to_frame_mdns.shortcut"))
    print("Signed shortcuts regenerated successfully.")
