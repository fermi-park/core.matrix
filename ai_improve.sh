#!/bin/bash
# ai_improve.sh - AI improvement workflow with live feedback

# Step 1: Ensure your fork is up-to-date
git fetch upstream
git checkout master  # Using master instead of main
git merge upstream/master
git push origin master

# Step 2: Create a new feature branch
BRANCH_NAME="ai-improvements-$(date +%Y%m%d%H%M%S)"
git checkout -b $BRANCH_NAME

# Step 3: Run Claude Code analysis with live output
echo "Running AI analysis... (showing live output)"
echo ""

# Use the --interactive flag to see real-time output
claude "Analyze this Clojure codebase for performance improvements in matrix operations.
Focus on:
1. Core matrix manipulation performance bottlenecks
2. Memory efficiency improvements
3. Algorithm optimizations
4. Code simplification opportunities

Make the top 3-5 improvements directly by modifying the source files.
Explain each change as you make it.
" --interactive | tee ai_analysis.log

echo ""
echo "AI analysis complete. Log saved to ai_analysis.log"

# Step 4: Check for changes
if [[ -z $(git status -s) ]]; then
  echo "No changes were made by the AI assistant."
  exit 0
fi

# Step 5: Commit changes
git add .
git commit -m "AI-generated improvements to matrix operations"

# Step 6: Push branch
git push -u origin $BRANCH_NAME

# Step 7: Set default repository for GitHub CLI
gh repo set-default $(git config --get remote.origin.url | sed 's/.*github.com[:\/]\(.*\).git/\1/')

# Step 8: Create a draft PR
gh pr create --base master --head $BRANCH_NAME --title "AI-Generated: Performance improvements" --body "This PR contains AI-suggested code improvements. See ai_analysis.log for details." --draft

echo "Draft PR created! Now setting up Graphite Diamond..."

# Step 9: Open PR in browser
gh pr view --web
