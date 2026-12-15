
## UI
### Agent Inspector
- [X] Move the generation
- [X] Remove desires predation
- [X] Dropdowns?
- [X] "Go To Agent" button
- [X] Add a radar chart for food preference?
- [X] Add units + a way to see stuff in metric, imperial, & pixels
- [X] Add current turn speed
- [X] Have the food preferences have the colors they refer to
- [X] Add commas in big numbers
- [X] **Have the "Follow" button actually follow**
- [X] Make it more clear when the agent you have selected dies
  - Could use some work
- [X] Add current wander angle (Maybe as compass visual w/ arrow for both heading & wander angle?)
  - [X] Maybe add an arrow for the selected turn too? (A dot on the ring instead, to keep it subtle)
  - [X] Maybe add a subtle indicator to show the max wander (Two ticks on the ring)
- [X] You can follow a dead agent (this is actually fine)
- [X] "Go to most recent descendant" button for dead agents
- [X] Add bite cooldown
- [X] Add "Kill" button
- [X] Clicking "K" to kill selected agent
- [X] In the food chart, make the lines towards the foods that poison them red

### Agent Spawner
- [X] Make it wide enough to fit the whole names
- [X] Allow user to click on an agent to get details before spawning
- [X] A way to delete agents
- [X] Show agents at full energy in the thumbnail?
- [ ] Opening the library & spawning agents can cause the game to freeze up for a bit. (fixed?)
- [ ] Spawning an agent can sometimes cause a crash (fixed?)
- [X] Can't open, out of memory error

### Agent Saving
- [X] Make the window match the style of everything else
- [ ] Generate names?
- [X] Should be typing by default when the window opens

### Main Menu
- [X] Make a main menu
- [X] Allow customizable default terrains
- [X] **Allow saving an entire game state**
- [X] Allow loading a terrain that's a different size than the current one
  - Scale agent positions
  - Respawn all food?
- [X] Double-clicking a save should launch it, you shouldn't have to hit the start button. Also, clicking one then hitting enter should work.
- [X] Typing in a save name, then hitting enter should save it.
- [X] The background could be the default terrain
- [X] Want to be able to have special characters in the save names
- [X] save deletion
- [ ] !!! WHEN STARTING A NEW GAME, ADD MENU TO SET IT UP (num agents, food, etc.)
- [X] Convenient way to delete terrains

### Hamburger Menu
- [X] Make the sim speed slider logarithmic
- [X] No way to get rid of the agent summary?
- [X] Hotkeys fire when you type in the Environment Manager's name field?

### Terrain Editing
- [X] **Painting under food should reset the food's cached terrain**
- [X] Add circular brushes
- [X] Add filling?

### Debug Panel
- [X] Have the num predations counter be per frame rather than per tick?
- [X] Completely redo it
- [X] Add food stuff

### !!! New Terrain Creation Screen
- [X] Add a screen where you can set the size, select a preset, etc. for a new terrain.
- [X] Allow the user to draw/edit terrains without being in an active sim
- [X] Add undo
- [X] Should start fitted to screen

### Settings
- [X] Looks kinda terrible right now
- [X] Add more settings?

### MISC.
- [X] Change the max zoom factor based on the world size
- [ ] Make the agents more visually distinct from food
- [ ] Improve general UI appearance, especially settings
- [X] Some popups aren't the same style as the rest of the UI
- [X] visual fade between certain terrain types? (grass - desert, grass - marsh, marsh - water)

## MISC.
- [ ] Add pixel to meter scale to size energy cost calculation?
- [X] !!! **Different foods more likely depending on location**
  - Could just do certain foods only grow in certain terrain
  - Could do different food more likely to spawn in certain terrain (makes updating food based on terrain changes harder)
  - Could have food actually go away, and spawn new food
    - Could allow like having certain foods spawn more NEAR water, which would be super cool
- [ ] Add memory?
- [X] Have poison food actually take health?
- [X] Maximizing the window should reset the camera
  - [ ] Should maybe actually just keep it at the same zoom it was before, but adjust it to be relative to the new display size?
- [ ] Should probably add better error handling in some spots
- [X] !! **Only allow agents to eat or attack when facing the other?**
  - [X] Not working anymore?
- [X] Keyboard shortcut for resetting the camera?
- [ ] Are the ui files named well/consistently?
- [X] Low difficulty keeps allowing agents to get really big. Have difficulty annealing depend on both number and size?
- [X] !! **Is difficulty saved in save files?**
- [X] Hitting crtl+S should save the game
  - [X] This works, but when you hit "back" from the save menu, it takes you to the main menu, which is counterintuitive. It should just take you straight back to the game.
  - [X] Gives no success confirmation
- [X] !! **ADD NEW DIFFICULTY VARIABLES TO SAVES**
- [X] !! *Make it so that vision radius can't go below the size of the agent*
- [X] Scale initial amount of food by the fertility of the map, so an all-desert area doesn't start with a ton of food
- [X] !! Food cap should be per cell, not global? (Lots of food in one spot means food can't grow other places)
- [ ] Add entity cramming? (too many entities in one spot start killing some)
- [ ] Generalize "along edge" food growing effects to work for any combination, not just water? 

- [ ] Terrain blending roundness is just blur, not roundness of the blobs


- [X] !!!!! **EATING SOMETHING YOU HAVE A LOW PREFERENCE FOR SHOULD STILL TAKE JUST AS BIG OF A BITE OUT OF THE PLANT, IT SHOULD JUST NOT GIVE YOU MUCH IN RETURN**
- [X] They can see their last eaten food, should they not be able to?
- [ ] !!!! Still can't get many species at once (Better now that the difficulty controller isn't inverting size rewards, maybe check off)
- [ ] Terrain blending roundness is just blur, not roundness of the blobs

### User Settings
- [ ] Give the user control over the difficulty annealing
- [ ] Freezing stats for a run or just species?
- [X] Set max fps
- [X] Player custom food types
- [X] Custom terrain types

### Stats
- [X] Add stats screen
- [X] Population over time
- [X] Latest generation (the highest generation agent in the sim)
- [X] Earliest generation (the lowest generation agent in the sim)
- [X] Oldest agent alive rn
- [X] How much of the genome space is currently occupied, plus over time (Hopefully give the user an idea of how genetically diverse their ecosystem is)
- [X] How many predations are happening over time (Maybe augmented with the number of agents alive at that time)
- [X] The death rate, probably augmented with the population (Shows the agent turnover vs long-living agents)
  - Needs work
- [X] Num species
- [X] Remove that description at the top of the panel
- [X] Add average size
- [X] Log button in kinda a weird spot, covering up the numbers for the right side y axis
- [ ] Should births, deaths, and predations be per capita?
- [ ] Do the stats calculations happen in the sim thread? (Probably shouldn't)
- [ ] Adding a new chart is kinda hard
- [ ] We already iterate through every agent, why not just do the stats tracking there? Wouldn't that be faster than 2 loops? (Unless we move to a new thread)
- [X] % y-axis labels can get over 100%, even when the content doesn't.
- [X] No matter how gently & slowly the difficulty starts to ramp up, it looks like huge spikes cuz we scale the y-axis on the population chart. Add a minimum y-axis zoom/stretch so it looks slower (Doesn't actually change anything, but should make the user feel better about it) [NVM?]
- [ ] Need a way for the y-axis min to come up to meet the range of seen values, so we can see how the size difficulty is changing while still keeping 1 = 100%
- [X] REALLY WANT SOME WAY TO SHOW SIZE, SIZE DIFFICULTY, AND NORMAL DIFFICULTY ALL ON ONE CHART (Eh maybe not actually)
- [X] Remember the user's choice of what graphs to have the log setting turned on
- [X] Add average food preference spread
- [X] Larger dropdowns for stat categories that hold multiple charts
- [X] Collapsing one chart should allow the other one on its row to expand
- [X] Add min/max lines to the average charts?
- [X] The difficulty lines that the controller has control over should be the only ones with the yellow dashed appearance to make it clear?
- [X] Make stats cards fill the available horizontal space?
- [ ] Custom chart creation?
- [X] Add chart for the amount of food?
- [X] Stats cards are wrapping to a second row now
- [X] Stats cards are too compressed, can't read the words. Make stats pane wider?

### Difficulty
- [X] Add number of species to the reward
- [X] Does starting a new game restart training if it finished in the previous one? Or do you have to restart the app?
- [X] !!!! **Seems to always do the opposite of what it should with the size difficulty**
- [X] Add species stuff to teacher?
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
- [ ] 

## The Lab
- [ ] Should probably be careful to be consistent with the terms "cloning" and "reproducing"

### Agents
- [ ] Add way to freeze all traits just like food types

### Terrains
- [ ] Add deleting terrains


## Bugs
- [X] Bug where an agent you're tracking will just disappear, but its stats don't give a reason for why it would be dead (health & energy > 0)
- [ ] All the Agents just randomly disappeared, but the number of agents shown didn't change (only happened once?)
- [X] Brain not using all the inputs?
- [X] The default environments should be recreated each time so they match the current screen size
- [X] When you start a new game, the interface freezes until it's loaded, then it pops up. Should add loading screen, or at least load the terrain up while we're waiting for the agents to spawn and stuff
- [X] Editor brush doesn't line up with the terrain perfectly (outline is slightly below everywhere)
- [X] Error message text often gets cutoff on popups
- [X] Spawn in view just like goes back and forth between two spots
- [X] When an agent is touching the edge, its raycasts don't hit the edge?