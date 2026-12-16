#!/bin/sh
# Lists every owner-decided item and every common-function item in the source.
# Usage:  sh tools/list-tags.sh owner     (or: common)
tag=$(echo "${1:-owner}" | tr a-z A-Z)
grep -rn "\[$tag\]" app/src
