#!/bin/bash
# run_claude_analysis.sh - Run Claude Code to analyze the core.matrix codebase

# Colors for output
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
RED='\033[0;31m'
NC='\033[0m' # No Color

echo -e "${BLUE}========= Starting Core.Matrix Analysis with Claude Code ==========${NC}"

# Create the analysis log file
TIMESTAMP=$(date +%Y%m%d%H%M%S)
LOG_FILE="claude_analysis_$TIMESTAMP.log"

# Create instructions file for Claude
cat > claude_instructions.md << 'EOL'
# Core.Matrix Performance Analysis

Please analyze this Clojure core.matrix codebase for performance improvements.

## Focus Areas
1. Matrix multiplication performance optimizations
2. Memory usage improvements for large matrices
3. Code simplification opportunities that maintain API compatibility
4. Vectorization improvements

## For each improvement
1. Carefully examine the code to ensure your changes maintain compatibility
2. Create a separate commit with a descriptive message following this format:
perf(component): Brief description of improvement

Why this change improves performance
Expected impact on memory/speed
Any potential trade-offs


Please identify 3-5 high-impact changes and implement them in separate commits.
When you're done, write "ANALYSIS COMPLETE" in your response.
EOL

echo -e "${YELLOW}Starting Claude Code analysis...${NC}"
echo -e "${BLUE}This may take several minutes. Claude will analyze the code and make improvements.${NC}"
echo -e "${YELLOW}Press Ctrl+C to stop the analysis at any time.${NC}\n"

# Run Claude Code with a timeout
# Note: The timeout ensures the script doesn't run indefinitely
timeout 45m claude < claude_instructions.md | tee "$LOG_FILE"

# Check if Claude completed successfully
if [ $? -eq 124 ]; then
echo -e "\n${RED}Claude analysis timed out after 45 minutes${NC}"
echo -e "${YELLOW}Check $LOG_FILE for partial results${NC}"
exit 1
elif [ $? -ne 0 ]; then
echo -e "\n${RED}Claude analysis failed with an error${NC}"
echo -e "${YELLOW}Check $LOG_FILE for details${NC}"
exit 2
else
echo -e "\n${GREEN}Claude analysis completed successfully${NC}"
echo -e "${YELLOW}Results saved to $LOG_FILE${NC}"
fi

echo -e "${BLUE}You can now run create_pr.sh to commit changes and create a PR${NC}"