#!/bin/bash
# ai_improve.sh - AI improvement workflow with visible output

# Step 1: Create a new feature branch (skipping the potentially problematic steps)
BRANCH_NAME="ai-improvements-$(date +%Y%m%d%H%M%S)"
git checkout -b $BRANCH_NAME

# Step 2: Run Claude Code analysis with visible output
echo "Running AI analysis..."

# Standard Claude Code command without extra flags
claude << EOF | tee ai_analysis.log
Analyze this Clojure codebase for performance improvements in matrix operations.
Focus on:
1. Core matrix manipulation performance bottlenecks
2. Memory efficiency improvements
3. Algorithm optimizations
4. Code simplification opportunities

Make the top 3-5 improvements directly by modifying the source files.
Explain each change as you make it.
EOF

echo "AI analysis complete. Log saved to ai_analysis.log"

# Step 3: Check for changes
if [[ -z $(git status -s) ]]; then
  echo "No changes were made by the AI assistant."
  exit 0
fi

# Step 4: Commit changes
git add .
git commit -m "AI-generated improvements to matrix operations"

# Step 5: Push branch
git push -u origin $BRANCH_NAME

# Step 6: Set default repository for GitHub CLI
gh repo set-default $(git config --get remote.origin.url | sed 's/.*github.com[:\/]\(.*\).git/\1/')

# Step 7: Create a draft PR
gh pr create --base $(git symbolic-ref refs/remotes/origin/HEAD | sed 's@^refs/remotes/origin/@@') --head $BRANCH_NAME --title "AI-Generated: Performance improvements" --body "This PR contains AI-suggested code improvements. See ai_analysis.log for details." --draft

echo "Draft PR created! Now setting up Graphite Diamond..."

# Step 8: Open PR in browser if created successfully
if gh pr view --web 2>/dev/null; then
  echo "PR opened in browser."
else
  echo "Could not open PR in browser. Please check GitHub manually."
fi