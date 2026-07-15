#!/bin/bash
# Make sure upstream remote exists
if ! git remote | grep -q "upstream"; then
  echo "Error: 'upstream' remote not found."
  echo "Please add the upstream remote first:"
  echo "git remote add upstream https://github.com/mikera/core.matrix.git"
  exit 1
fi

# Fetch latest from upstream
echo "Fetching latest from upstream..."
git fetch upstream

# Get default branch name
UPSTREAM_DEFAULT_BRANCH=$(git remote show upstream | grep 'HEAD branch' | cut -d' ' -f5)
echo "Upstream default branch is: $UPSTREAM_DEFAULT_BRANCH"

# Reset local branch to match upstream
echo "Resetting local $UPSTREAM_DEFAULT_BRANCH to match upstream..."
git checkout $UPSTREAM_DEFAULT_BRANCH
git reset --hard upstream/$UPSTREAM_DEFAULT_BRANCH

# Force push to origin
echo "Force pushing to origin..."
git push origin $UPSTREAM_DEFAULT_BRANCH --force

# Delete all other local branches
echo "Deleting all other local branches..."
git branch | grep -v "^\* $UPSTREAM_DEFAULT_BRANCH$" | xargs -r git branch -D

echo "Fork reset complete!"