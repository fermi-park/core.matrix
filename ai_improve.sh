#!/bin/bash
# ai_improve.sh - AI improvement workflow with cleanup for repeated demos

# Colors for output
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

echo -e "${BLUE}========= Starting Core.Matrix AI Improvement Demo ==========${NC}"

# Save current branch to return to it later
ORIGINAL_BRANCH=$(git branch --show-current)
echo -e "${YELLOW}Current branch: $ORIGINAL_BRANCH (will return here after demo)${NC}"

# Create timestamp for unique branch naming
TIMESTAMP=$(date +%Y%m%d%H%M%S)
BRANCH_NAME="ai-improvements-$TIMESTAMP"

# Cleanup function to run on exit or error
cleanup() {
    echo -e "\n${YELLOW}Cleaning up and restoring original state...${NC}"
    # Save the log file if it exists
    if [ -f ai_analysis.log ]; then
        cp ai_analysis.log ai_analysis_$TIMESTAMP.log
        echo "Analysis log saved as ai_analysis_$TIMESTAMP.log"
    fi
    
    # Return to original branch
    git checkout $ORIGINAL_BRANCH 2>/dev/null
    echo -e "${GREEN}Returned to branch: $ORIGINAL_BRANCH${NC}"
    
    echo -e "${BLUE}========= Demo Run Complete ==========${NC}"
}

# Set up cleanup to run on exit
trap cleanup EXIT

# Step 1: Create a new feature branch
echo -e "\n${YELLOW}Creating new branch: $BRANCH_NAME${NC}"
git checkout -b $BRANCH_NAME

# Step 2: Run Claude Code analysis with visible output
echo -e "\n${YELLOW}Running AI analysis on core.matrix codebase...${NC}"
echo -e "${BLUE}Claude is analyzing the code. This will take a few minutes...${NC}\n"

# Use heredoc to feed input to Claude and tee to capture output
claude << 'CLAUDE_PROMPT' | tee ai_analysis.log
I'd like you to analyze this Clojure core.matrix codebase for performance improvements.

Please focus on:
1. Matrix multiplication performance optimizations
2. Memory usage improvements for large matrices
3. Code simplification opportunities that maintain API compatibility
4. Vectorization improvements

For each improvement you identify:
1. Carefully examine the code to ensure your changes maintain compatibility
2. Create a separate commit with a descriptive message following this format:
   "perf(component): Brief description of improvement
   
   - Why this change improves performance
   - Expected impact on memory/speed
   - Any potential trade-offs"

Once you've completed your analysis and made improvements, please write "ANALYSIS COMPLETE"
CLAUDE_PROMPT

echo -e "\n${GREEN}AI analysis complete. Log saved to ai_analysis.log${NC}"

# Step 3: Check for changes
if [[ -z $(git status -s) ]]; then
  echo -e "${YELLOW}No changes were made by the AI assistant.${NC}"
  exit 0
fi

# Step 4: Commit changes if not already committed by Claude
if [[ -n $(git status -s) ]]; then
  echo -e "\n${YELLOW}Committing remaining changes...${NC}"
  git add .
  git commit -m "feat(matrix): Additional AI-suggested improvements

  - Includes remaining changes identified by Claude
  - Completes the automated analysis phase
  - Ready for human review"
fi

# Step 5: Push branch
echo -e "\n${YELLOW}Pushing branch to remote...${NC}"
git push -u origin $BRANCH_NAME

# Step 6: Set default repository for GitHub CLI if needed
if ! gh repo view &>/dev/null; then
  echo -e "\n${YELLOW}Setting default repository for GitHub CLI...${NC}"
  gh repo set-default $(git config --get remote.origin.url | sed 's/.*github.com[:\/]\(.*\).git/\1/')
fi

# Step 7: Create a draft PR
echo -e "\n${YELLOW}Creating draft PR...${NC}"
DEFAULT_BRANCH=$(git symbolic-ref refs/remotes/origin/HEAD 2>/dev/null | sed 's@^refs/remotes/origin/@@' || echo "master")
gh pr create --base $DEFAULT_BRANCH --head $BRANCH_NAME --title "AI-Generated: Performance improvements" --body "This PR contains AI-suggested code improvements. See ai_analysis.log for details." --draft || echo -e "${YELLOW}Could not create PR. You may need to create it manually on GitHub.${NC}"

# Step 8: Open PR in browser if created successfully
if gh pr view --web 2>/dev/null; then
  echo -e "${GREEN}PR opened in browser.${NC}"
else
  echo -e "${YELLOW}Could not open PR in browser. Please check GitHub manually.${NC}"
fi

echo -e "\n${GREEN}Branch '$BRANCH_NAME' is ready with AI improvements.${NC}"
echo -e "${BLUE}You can now set up Graphite Diamond to review these changes.${NC}"

# Cleanup function will automatically run thanks to the trap we set