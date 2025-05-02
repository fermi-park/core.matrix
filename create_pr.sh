#!/bin/bash
# create_pr.sh - Handle git operations and PR creation for core.matrix improvements

# Colors for output
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
RED='\033[0;31m'
NC='\033[0m' # No Color

echo -e "${BLUE}========= Creating PR for Core.Matrix Improvements ==========${NC}"

# Save current branch to return to it later
ORIGINAL_BRANCH=$(git branch --show-current 2>/dev/null || echo "master")
echo -e "${YELLOW}Current branch: $ORIGINAL_BRANCH (will return here after demo)${NC}"

# Create timestamp for unique branch naming
TIMESTAMP=$(date +%Y%m%d%H%M%S)
BRANCH_NAME="ai-improvements-$TIMESTAMP"

# Cleanup function to run on exit or error
cleanup() {
    echo -e "\n${YELLOW}Cleaning up and restoring original state...${NC}"
    
    # Return to original branch
    git checkout $ORIGINAL_BRANCH 2>/dev/null
    echo -e "${GREEN}Returned to branch: $ORIGINAL_BRANCH${NC}"
    
    echo -e "${BLUE}========= PR Creation Complete ==========${NC}"
}

# Set up cleanup to run on exit
trap cleanup EXIT INT TERM

# Step 1: Create a new feature branch
echo -e "\n${YELLOW}Creating new branch: $BRANCH_NAME${NC}"
git checkout -b $BRANCH_NAME

# Step 2: Check for changes made by Claude
if [[ -z $(git status -s) ]]; then
  echo -e "${YELLOW}No changes found. Did Claude make any improvements?${NC}"
  echo -e "${YELLOW}If Claude made commits directly, they should already be visible.${NC}"
  echo -e "${YELLOW}If not, please examine the analysis log and manually apply changes.${NC}"
else
  # Step 3: Commit any uncommitted changes
  echo -e "\n${YELLOW}Committing changes...${NC}"
  git add .
  git commit -m "feat(matrix): AI-suggested performance improvements

  - Includes changes identified by Claude analysis
  - Focuses on matrix multiplication and memory optimization
  - Ready for human review"
  
  echo -e "${GREEN}Changes committed successfully${NC}"
fi

# Step 4: Push branch to remote
echo -e "\n${YELLOW}Pushing branch to remote...${NC}"
if git push -u origin $BRANCH_NAME; then
  echo -e "${GREEN}Branch pushed successfully${NC}"
else
  echo -e "${RED}Failed to push branch${NC}"
  echo -e "${YELLOW}You can still continue with PR creation for local changes${NC}"
fi

# Step 5: Set default repository for GitHub CLI if needed
if command -v gh &>/dev/null; then
  if ! gh repo view &>/dev/null; then
    echo -e "\n${YELLOW}Setting default repository for GitHub CLI...${NC}"
    gh repo set-default $(git config --get remote.origin.url | sed 's/.*github.com[:\/]\(.*\)\.git/\1/' 2>/dev/null || echo "")
  fi

  # Step 6: Create a draft PR
  echo -e "\n${YELLOW}Creating draft PR...${NC}"
  DEFAULT_BRANCH=$(git symbolic-ref refs/remotes/origin/HEAD 2>/dev/null | sed 's@^refs/remotes/origin/@@' || echo "master")
  
  # Find the latest analysis log file
  LATEST_LOG=$(ls -t claude_analysis_*.log 2>/dev/null | head -1)
  BODY_TEXT="This PR contains AI-suggested performance improvements for core.matrix."
  
  if [[ -n "$LATEST_LOG" ]]; then
    BODY_TEXT="$BODY_TEXT\n\nAnalysis log: $LATEST_LOG"
  fi
  
  if gh pr create --base $DEFAULT_BRANCH --head $BRANCH_NAME --title "AI-Generated: Performance improvements" --body "$BODY_TEXT" --draft; then
    echo -e "${GREEN}Draft PR created successfully${NC}"
    
    # Step 7: Open PR in browser
    if gh pr view --web; then
      echo -e "${GREEN}PR opened in browser${NC}"
    else
      echo -e "${YELLOW}Could not open PR in browser. Please check GitHub manually.${NC}"
    fi
  else
    echo -e "${RED}Failed to create PR${NC}"
    echo -e "${YELLOW}You may need to create it manually on GitHub${NC}"
  fi
else
  echo -e "${YELLOW}GitHub CLI not installed. Skipping PR creation.${NC}"
  echo -e "${YELLOW}Please create PR manually on GitHub.${NC}"
fi

echo -e "\n${GREEN}Branch '$BRANCH_NAME' is ready with AI improvements${NC}"
echo -e "${BLUE}You can now set up Graphite Diamond to review these changes${NC}"

# Cleanup function will automatically run thanks to the trap we set