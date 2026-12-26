
## UI
### Agent Inspector
- [X] In the food chart, make the lines towards the foods that poison them red
- [ ] The actions buttons don't look great
- [ ] The key for the food preferences chart makes the whole thing really wide
- [ ] Dragging a whole group
- [ ] Should probably h

### Agent Saving
- [ ] Generate names?

### Main Menu
- [X] !!! WHEN STARTING A NEW GAME, ADD MENU TO SET IT UP (num agents, food, etc.)
- [X] Convenient way to delete terrains

### Hamburger Menu
- [X] Remove units button

### Settings
- [X] Looks kinda unprofessional right now

### Terrain Editor
- [X] Button to start playing with the designed terrain

### MISC.
- [ ] Make the agents more visually distinct from food
- [ ] Improve general UI appearance, especially settings
- [ ] Terrain blending roundness is just blur, not roundness of the blobs


## MISC.
- [ ] Add pixel to meter scale to size energy cost calculation?
- [ ] Add memory?
- [X] Maximizing the window should reset the camera
  - [ ] Should maybe actually just keep it at the same zoom it was before, but adjust it to be relative to the new display size?
- [ ] Should probably add better error handling in some spots
- [ ] Are the ui files named well/consistently?
- [X] Add entity cramming? (too many entities in one spot start killing some (specifically when touching the edge))
- [ ] Clicking somewhere else when you have a group of agents selected should deselect (If not dragging) (Maybe not cuz shit+click already does?)

### User Settings
- [X] Give the user control over the difficulty annealing
- [X] Freezing stats for a run or just species?
- [X] Player custom food types

### Stats
- [ ] Should births, deaths, and predations be per capita?
- [ ] Do the stats calculations happen in the sim thread? (Probably shouldn't)
- [ ] Adding a new chart is kinda hard
- [ ] We already iterate through every agent, why not just do the stats tracking there? Wouldn't that be faster than 2 loops? (Unless we move to a new thread)
- [ ] Need a way for the y-axis min to come up to meet the range of seen values, so we can see how the size difficulty is changing while still keeping 1 = 100%
- [ ] Custom chart creation?
- [ ] Looks kinda messy


### Difficulty
- [ ] Add all the new stats recordings to the controller? (Vision radius, food preferences, etc.)
- [ ] The number of species has a LOT of noise at higher populations, could it be impacting training?
- [ ] Reward for faster completion (Maybe only after hitting 100% once?)

### User Interactions
- [X] Feed
- [X] Clone
- [X] Reproduce
- [X] Spawn 10
- [X] Kill whole species
- [X] Highlight whole species
- [X] Move
- [X] Change food preference
- [X] Edit stats (also make like a seprate agent making screen?)
- [ ] Others?
- [X] Add way to highlight all the agents in an area and then interact with them (kill them at the very least)


## The Lab
- [ ] Should probably be careful to be consistent with the terms "cloning" and "reproducing"

### Agents
- [X] Add way to freeze all traits just like food types

### Terrains
- [X] Add deleting terrains

## Bugs
- [X] Spawn in view & spawn randomly just like goes back and forth between two spots
- [X] When an agent is touching the edge, its raycasts don't hit the edge?
- [X] Raycasts don't show up right away if you select an agent while paused